package main

import (
	"context"
	"errors"
	"fmt"
	"log"
	"net"
	"net/http"
	"net/http/httputil"
	"net/url"
	"os"
	"os/exec"
	"os/signal"
	"regexp"
	"strconv"
	"strings"
	"syscall"
	"time"
)

const readyPath = "/actuator/health/readiness"

var renderHost = regexp.MustCompile(`^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.onrender\.com$`)

func main() {
	if err := run(); err != nil {
		log.Print(err)
		os.Exit(1)
	}
}

func run() error {
	host := os.Getenv("RENDER_EXTERNAL_HOSTNAME")
	if !renderHost.MatchString(host) {
		return errors.New("RENDER_EXTERNAL_HOSTNAME deve identificar o subdomínio onrender.com")
	}
	port := os.Getenv("PORT")
	if port == "" {
		port = "10000"
	}
	portNumber, err := strconv.Atoi(port)
	if err != nil || portNumber < 1024 || portNumber > 65535 || portNumber == 8080 || portNumber == 8081 {
		return errors.New("PORT inválida ou reservada para o loopback")
	}

	edge, err := net.Listen("tcp4", net.JoinHostPort("0.0.0.0", port))
	if err != nil {
		return fmt.Errorf("não foi possível abrir a porta do proxy: %w", err)
	}
	defer edge.Close()

	ctx, stopSignals := signal.NotifyContext(context.Background(), syscall.SIGTERM, os.Interrupt)
	defer stopSignals()
	java := exec.Command("java", "-Xmx256m", "-XX:ActiveProcessorCount=2", "-jar", "/app/agenda.jar",
		"--spring.profiles.active=prod", "--server.address=127.0.0.1", "--server.port=8080")
	java.Stdout, java.Stderr = os.Stdout, os.Stderr
	if err := java.Start(); err != nil {
		return fmt.Errorf("não foi possível iniciar o Java: %w", err)
	}
	javaDone := make(chan error, 1)
	go func() { javaDone <- java.Wait() }()

	app := &url.URL{Scheme: "http", Host: "127.0.0.1:8080"}
	server := &http.Server{
		Handler: edgeHandler(host, app, "http://127.0.0.1:8081"+readyPath),
		ReadHeaderTimeout: 5 * time.Second, IdleTimeout: 30 * time.Second,
		ReadTimeout: 15 * time.Second, WriteTimeout: 25 * time.Second, MaxHeaderBytes: 32 * 1024,
	}
	edgeDone := make(chan error, 1)
	go func() { edgeDone <- server.Serve(edge) }()
	log.Printf("Proxy do staging na porta %s, com aplicação em loopback", port)

	var cause error
	javaExited := false
	select {
	case <-ctx.Done():
	case err := <-edgeDone:
		cause = fmt.Errorf("proxy encerrou inesperadamente: %w", err)
	case err := <-javaDone:
		javaExited = true
		cause = fmt.Errorf("Java encerrou inesperadamente: %v", err)
	}

	drainCtx, cancelDrain := context.WithTimeout(context.Background(), 4*time.Second)
	if err := server.Shutdown(drainCtx); err != nil {
		_ = server.Close()
	}
	cancelDrain()
	if !javaExited {
		_ = java.Process.Signal(syscall.SIGTERM)
		timer := time.NewTimer(24 * time.Second)
		defer timer.Stop()
		select {
		case <-javaDone:
		case <-timer.C:
			_ = java.Process.Kill()
			<-javaDone
		}
	}
	return cause
}

func edgeHandler(host string, app *url.URL, healthURL string) http.Handler {
	transport := http.DefaultTransport.(*http.Transport).Clone()
	transport.Proxy = nil
	transport.ResponseHeaderTimeout = 15 * time.Second
	proxy := &httputil.ReverseProxy{
		Transport: transport,
		Rewrite: func(req *httputil.ProxyRequest) {
			req.SetURL(app)
			req.Out.Host = host
			for name := range req.Out.Header {
				key := strings.ToLower(name)
				if key == "forwarded" || strings.HasPrefix(key, "x-forwarded-") ||
					key == "x-real-ip" || key == "true-client-ip" || key == "cf-connecting-ip" {
					delete(req.Out.Header, name)
				}
			}
			// Render redirects incoming HTTP to HTTPS before forwarding; its
			// Free service does not accept private-network ingress.
			req.Out.Header.Set("X-Forwarded-Proto", "https")
			req.Out.Header.Set("X-Forwarded-Host", host)
			// Do not forward any claimed visitor IP. Rate limits share loopback.
		},
		ErrorHandler: proxyError(time.Now()),
	}
	health := &http.Client{Transport: transport, Timeout: 3 * time.Second, CheckRedirect: func(
		req *http.Request, via []*http.Request) error { return http.ErrUseLastResponse }}
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/_render/ready" && r.URL.RawPath == "" {
			if r.Method != http.MethodGet {
				w.WriteHeader(http.StatusMethodNotAllowed)
				return
			}
			w.Header().Set("Cache-Control", "no-store")
			req, err := http.NewRequestWithContext(r.Context(), http.MethodGet, healthURL, nil)
			if err == nil {
				var res *http.Response
				res, err = health.Do(req)
				if err == nil {
					defer res.Body.Close()
					if res.StatusCode == http.StatusOK {
						w.WriteHeader(http.StatusNoContent)
						return
					}
				}
			}
			w.WriteHeader(http.StatusServiceUnavailable)
			return
		}
		if !strings.EqualFold(r.Host, host) {
			http.Error(w, "Host inválido.", http.StatusBadRequest)
			return
		}
		if !publicPath(r.URL.Path) || r.URL.RawPath != "" || strings.ContainsAny(r.URL.Path, ";\\") {
			http.NotFound(w, r)
			return
		}
		proxy.ServeHTTP(w, r)
	})
}

func publicPath(p string) bool {
	switch p {
	case "/", "/login", "/logout", "/favicon.ico", "/error", "/robots.txt", "/agenda", "/panel":
		return true
	}
	for _, prefix := range []string{"/agenda/", "/panel/", "/css/", "/js/"} {
		if strings.HasPrefix(p, prefix) {
			// Avoid ambiguous routing or prefix bypass in either HTTP server.
			for _, segment := range strings.Split(p, "/") {
				if segment == "." || segment == ".." {
					return false
				}
			}
			return true
		}
	}
	return false
}

// Only retry a browser navigation while the local Java listener is starting.
// Never refresh a form submission, an upstream response or a slow live request.
func proxyError(started time.Time) func(http.ResponseWriter, *http.Request, error) {
	return func(w http.ResponseWriter, r *http.Request, err error) {
		w.Header().Set("Cache-Control", "no-store")
		path := r.URL.Path
		page := path == "/" || path == "/login" || path == "/panel" || path == "/agenda" ||
			strings.HasPrefix(path, "/panel/") || strings.HasPrefix(path, "/agenda/")
		if page && (r.Method == http.MethodGet || r.Method == http.MethodHead) &&
			strings.Contains(r.Header.Get("Accept"), "text/html") &&
			errors.Is(err, syscall.ECONNREFUSED) && time.Since(started) < 3*time.Minute {
			w.Header().Set("Content-Type", "text/html; charset=utf-8")
			w.Header().Set("Retry-After", "10")
			w.Header().Set("Referrer-Policy", "no-referrer")
			w.WriteHeader(http.StatusServiceUnavailable)
			if r.Method == http.MethodGet {
				_, _ = w.Write([]byte(startingPage))
			}
			return
		}
		http.Error(w, "Serviço temporariamente indisponível.", http.StatusServiceUnavailable)
	}
}

const startingPage = `<!doctype html>
<html lang="pt-BR">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="refresh" content="10">
<title>Abrindo a agenda · AgendaFácil</title>
<style>
body { margin: 12vh auto; padding: 0 1.25rem; max-width: 31rem; font: 1.1rem/1.5 system-ui, sans-serif; color: #172924; }
h1 { font-size: 1.6rem; line-height: 1.25; }
</style>
</head>
<body>
<main>
<strong>AgendaFácil</strong>
<h1>A agenda está iniciando</h1>
<p>Depois de um tempo sem uso, a primeira visita pode demorar um pouco.</p>
<p>Esta página vai tentar abrir de novo em 10 segundos. Pode esperar aqui.</p>
</main>
</body>
</html>`
