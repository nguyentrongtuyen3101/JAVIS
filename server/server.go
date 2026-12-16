package main

import (
	"context"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/json"
	"errors"
	"log"
	"net/http"
	"regexp"
	"strings"
	"time"
)

const maxBody = 16 << 10

var sessionIDRe = regexp.MustCompile(`^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$`)

type askFunc func(ctx context.Context, text, sessionID string) (Reply, error)

// newHandler tạo các đường dẫn của server. Câu trả lời lỗi cũng có "say" để app đọc lên.
func newHandler(token string, ask askFunc) http.Handler {
	mux := http.NewServeMux()
	busy := make(chan struct{}, 1) // mỗi lúc chỉ chạy một câu

	mux.HandleFunc("POST /ask", func(w http.ResponseWriter, r *http.Request) {
		var req struct {
			Text      string `json:"text"`
			SessionID string `json:"session_id"`
		}
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, maxBody)).Decode(&req); err != nil {
			fail(w, http.StatusBadRequest, "Yêu cầu gửi lên không hợp lệ.")
			return
		}
		req.Text = strings.TrimSpace(req.Text)
		if req.Text == "" {
			fail(w, http.StatusBadRequest, "Tôi chưa nghe thấy bạn nói gì.")
			return
		}
		if req.SessionID != "" && !sessionIDRe.MatchString(req.SessionID) {
			fail(w, http.StatusBadRequest, "Mã phiên không hợp lệ.")
			return
		}

		select {
		case busy <- struct{}{}:
			defer func() { <-busy }()
		default:
			fail(w, http.StatusTooManyRequests, "Tôi đang xử lý câu trước, bạn chờ chút nhé.")
			return
		}

		start := time.Now()
		reply, err := ask(r.Context(), req.Text, req.SessionID)
		took := time.Since(start).Round(time.Millisecond)
		if err != nil {
			log.Printf("ask lỗi sau %s: %v", took, err)
			if errors.Is(err, context.DeadlineExceeded) {
				fail(w, http.StatusGatewayTimeout, "Việc này lâu quá nên tôi đã dừng lại.")
				return
			}
			fail(w, http.StatusBadGateway, "Tôi gặp lỗi khi xử lý, bạn thử lại nhé.")
			return
		}
		log.Printf("ask xong sau %s", took)
		writeJSON(w, http.StatusOK, reply)
	})

	mux.HandleFunc("GET /health", func(w http.ResponseWriter, r *http.Request) {
		writeJSON(w, http.StatusOK, map[string]bool{"ok": true})
	})

	return requireToken(token, mux)
}

func requireToken(token string, next http.Handler) http.Handler {
	want := sha256.Sum256([]byte(token))
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		got, ok := strings.CutPrefix(r.Header.Get("Authorization"), "Bearer ")
		sum := sha256.Sum256([]byte(got))
		if !ok || subtle.ConstantTimeCompare(sum[:], want[:]) != 1 {
			fail(w, http.StatusUnauthorized, "Sai token, bạn kiểm tra lại phần cài đặt.")
			return
		}
		next.ServeHTTP(w, r)
	})
}

func fail(w http.ResponseWriter, status int, say string) {
	writeJSON(w, status, Reply{Say: say, Actions: []Action{}})
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	if err := json.NewEncoder(w).Encode(v); err != nil {
		log.Printf("ghi câu trả lời: %v", err)
	}
}
