package main

import (
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"syscall"
	"testing"
	"time"
)

func TestForwardedAndHost(t *testing.T) {
	const host = "staging-example.onrender.com"
	app := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		for _, name := range []string{"Forwarded", "X-Forwarded-For", "X-Forwarded-Port", "X-Forwarded-Prefix", "X-Real-IP", "True-Client-Ip", "CF-Connecting-IP"} {
			if value := r.Header.Get(name); value != "" {
				t.Errorf("%s forwarded: %s", name, value)
			}
		}
		if r.Host != host || r.Header.Get("X-Forwarded-Host") != host || r.Header.Get("X-Forwarded-Proto") != "https" {
			t.Errorf("wrong origin: host=%s forwarded=%s/%s", r.Host, r.Header.Get("X-Forwarded-Proto"), r.Header.Get("X-Forwarded-Host"))
		}
		w.WriteHeader(http.StatusNoContent)
	}))
	defer app.Close()
	u, _ := url.Parse(app.URL)
	h := edgeHandler(host, u, "")
	request := httptest.NewRequest(http.MethodGet, "http://"+host+"/login", nil)
	for _, name := range []string{"Forwarded", "X-Forwarded-For", "X-Forwarded-Port", "X-Forwarded-Prefix", "X-Real-IP", "True-Client-Ip", "CF-Connecting-IP", "X-Forwarded-Host", "X-Forwarded-Proto"} {
		request.Header.Set(name, "spoofed")
	}
	res := httptest.NewRecorder()
	h.ServeHTTP(res, request)
	if res.Code != http.StatusNoContent {
		t.Fatalf("login not forwarded: %d", res.Code)
	}

	res = httptest.NewRecorder()
	h.ServeHTTP(res, httptest.NewRequest(http.MethodGet, "http://example.invalid/login", nil))
	if res.Code != http.StatusBadRequest {
		t.Fatalf("untrusted host: %d", res.Code)
	}
	for _, p := range []string{"/actuator", readyPath, "/panel/../actuator", "/panel/%2e%2e/actuator", "/panel;x/actuator"} {
		res = httptest.NewRecorder()
		h.ServeHTTP(res, httptest.NewRequest(http.MethodGet, "http://"+host+p, nil))
		if res.Code != http.StatusNotFound {
			t.Errorf("unsafe path %s: %d", p, res.Code)
		}
	}
}

func TestReadinessHasNoDetails(t *testing.T) {
	const host = "staging-example.onrender.com"
	for _, tc := range []struct {
		status, want int
	}{{http.StatusOK, http.StatusNoContent}, {http.StatusServiceUnavailable, http.StatusServiceUnavailable}} {
		health := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			if r.URL.Path != readyPath || len(r.URL.Query()) != 0 || r.Header.Get("Authorization") != "" {
				t.Errorf("unexpected health request")
			}
			w.WriteHeader(tc.status)
			_, _ = io.WriteString(w, "internal details")
		}))
		h := edgeHandler(host, &url.URL{}, health.URL+readyPath)
		res := httptest.NewRecorder()
		req := httptest.NewRequest(http.MethodGet, "http://"+host+"/_render/ready?ignored=true", nil)
		req.Header.Set("Authorization", "test")
		h.ServeHTTP(res, req)
		health.Close()
		if res.Code != tc.want || res.Body.Len() != 0 || !strings.Contains(res.Header().Get("Cache-Control"), "no-store") {
			t.Errorf("readiness leaked data or returned wrong status: %d, %q", res.Code, res.Body.String())
		}
	}
}

func TestColdStartThroughProxy(t *testing.T) {
	const host = "staging-example.onrender.com"
	app := httptest.NewServer(http.NotFoundHandler())
	u, _ := url.Parse(app.URL)
	app.Close() // Loopback connection refused, as before Java starts listening.
	h := edgeHandler(host, u, u.String()+readyPath)
	for _, tc := range []struct {
		method, path, accept string
		starting             bool
	}{
		{"GET", "/login?next=private-value", "text/html,application/xhtml+xml", true},
		{"GET", "/agenda/loja", "text/html", true},
		{"HEAD", "/panel", "text/html", true},
		{"POST", "/login", "text/html", false},
		{"POST", "/agenda/loja/confirmar", "text/html", false},
		{"GET", "/js/app.js", "text/html", false},
		{"GET", "/panel", "application/json", false},
		{"GET", "/_render/ready", "text/html", false},
	} {
		req := httptest.NewRequest(tc.method, "http://"+host+tc.path, nil)
		req.Header.Set("Accept", tc.accept)
		w := httptest.NewRecorder()
		h.ServeHTTP(w, req)
		if w.Code != 503 || w.Header().Get("Cache-Control") != "no-store" {
			t.Errorf("%s %s: unexpected response %d %v", tc.method, tc.path, w.Code, w.Header())
		}
		if (w.Header().Get("Retry-After") == "10") != tc.starting ||
			strings.HasPrefix(w.Header().Get("Content-Type"), "text/html") != tc.starting {
			t.Errorf("%s %s: incorrect retry headers %v", tc.method, tc.path, w.Header())
		}
		body := w.Body.String()
		if strings.Contains(body, "private-value") ||
			strings.Contains(body, `http-equiv="refresh" content="10"`) != (tc.starting && tc.method == "GET") ||
			((tc.method == "HEAD" || tc.path == "/_render/ready") && body != "") {
			t.Errorf("%s %s: unexpected body %q", tc.method, tc.path, body)
		}
	}
}

func TestNoRefreshAfterStartupOrOnTimeout(t *testing.T) {
	for _, tc := range []struct {
		started time.Time
		err     error
	}{{time.Now().Add(-4 * time.Minute), syscall.ECONNREFUSED}, {time.Now(), context.DeadlineExceeded}} {
		req := httptest.NewRequest("GET", "/login", nil)
		req.Header.Set("Accept", "text/html")
		w := httptest.NewRecorder()
		proxyError(tc.started)(w, req, tc.err)
		if w.Code != 503 || w.Header().Get("Retry-After") != "" || strings.Contains(w.Body.String(), "refresh") {
			t.Errorf("unexpected retry for %v", tc.err)
		}
	}
}

func TestApplicationUnavailableResponsePassesThrough(t *testing.T) {
	const host = "staging-example.onrender.com"
	app := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusServiceUnavailable)
		_, _ = io.WriteString(w, "from Java")
	}))
	defer app.Close()
	u, _ := url.Parse(app.URL)
	req := httptest.NewRequest("GET", "http://"+host+"/login", nil)
	req.Header.Set("Accept", "text/html")
	w := httptest.NewRecorder()
	edgeHandler(host, u, "").ServeHTTP(w, req)
	if w.Code != 503 || w.Body.String() != "from Java" || w.Header().Get("Retry-After") != "" {
		t.Errorf("application error was replaced: %d %q", w.Code, w.Body.String())
	}
}
