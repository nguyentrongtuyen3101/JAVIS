// Server Jarvis: nhận câu nói từ app Android, hỏi Claude Code và trả về câu đọc + hành động.
package main

import (
	"context"
	"errors"
	"flag"
	"log"
	"net"
	"net/http"
	"net/url"
	"os"
	"os/signal"
	"path/filepath"
	"syscall"
	"time"
)

func main() {
	envPath := flag.String("env", ".env", "đường dẫn file cấu hình")
	listen := flag.String("listen", "", "IP:cổng, thay cho JARVIS_LISTEN (dùng 127.0.0.1:8788 khi chạy kèm Docker)")
	gateway := flag.String("gateway", "", "chỉ làm cổng vào và chuyển tới server ở địa chỉ này; dùng trong Docker, token lấy từ biến môi trường JARVIS_TOKEN")
	flag.Parse()

	if *gateway != "" {
		runGateway(*gateway)
		return
	}
	cfg, err := loadConfig(*envPath, *listen)
	if err != nil {
		log.Fatalf("cấu hình: %v", err)
	}
	exe, err := os.Executable()
	if err != nil {
		log.Fatal(err)
	}
	screen := filepath.Join(filepath.Dir(exe), "screen.py")
	if _, err := os.Stat(screen); err != nil {
		log.Fatalf("công cụ màn hình: %v", err)
	}
	jarvis := &Jarvis{
		claude:  Claude{Bin: cfg.Bin, WorkDir: cfg.WorkDir, Screen: screen, Timeout: cfg.Timeout},
		desktop: newDesktop(),
	}
	log.Printf("Jarvis nghe ở http://%s, thư mục làm việc %s", cfg.Listen, cfg.WorkDir)
	serve(cfg.Listen, newHandler(cfg.Token, jarvis.Ask), cfg.Timeout+30*time.Second)
}

// runGateway nghe trên mọi địa chỉ trong container. Cổng mở ra ngoài do compose.yaml quyết định.
func runGateway(upstream string) {
	u, err := url.Parse(upstream)
	if err != nil || u.Scheme != "http" || u.Host == "" {
		log.Fatalf("-gateway phải có dạng http://máy:cổng, nhận được %q", upstream)
	}
	token := os.Getenv("JARVIS_TOKEN")
	if len(token) < minToken {
		log.Fatal(errShortToken)
	}
	log.Printf("Cổng Jarvis nghe ở :8787, chuyển tới %s", u)
	serve(":8787", newGateway(token, u), 0) // thời gian tối đa do server trên PC giới hạn
}

// serve chạy tới khi nhận tín hiệu dừng.
func serve(addr string, h http.Handler, writeTimeout time.Duration) {
	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()
	srv := &http.Server{
		Addr:              addr,
		BaseContext:       func(net.Listener) context.Context { return ctx }, // tắt server thì huỷ luôn việc đang làm
		Handler:           h,
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       15 * time.Second,
		WriteTimeout:      writeTimeout,
	}

	done := make(chan struct{})
	go func() {
		defer close(done)
		<-ctx.Done()
		sctx, cancel := context.WithTimeout(context.Background(), 8*time.Second) // Claude có 5 giây để dừng
		defer cancel()
		if srv.Shutdown(sctx) != nil {
			srv.Close()
		}
	}()

	if err := srv.ListenAndServe(); !errors.Is(err, http.ErrServerClosed) {
		log.Fatal(err)
	}
	<-done
}
