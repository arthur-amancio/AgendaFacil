package main

import (
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"testing"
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
