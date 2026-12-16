package main

import (
	"bufio"
	"errors"
	"fmt"
	"net/netip"
	"os"
	"path/filepath"
	"strings"
	"time"
)

type Config struct {
	Token   string
	Listen  string
	Bin     string
	WorkDir string
	Timeout time.Duration
}

// Dải IP Tailscale cấp cho các máy.
var tailscaleNets = []netip.Prefix{
	netip.MustParsePrefix("100.64.0.0/10"),
	netip.MustParsePrefix("fd7a:115c:a1e0::/48"),
}

const minToken = 32

var errShortToken = fmt.Errorf("JARVIS_TOKEN phải dài ít nhất %d ký tự", minToken)

// loadConfig đọc file cấu hình. listen khác rỗng thì thay cho JARVIS_LISTEN.
func loadConfig(path, listen string) (Config, error) {
	env, err := readEnvFile(path)
	if err != nil {
		return Config{}, err
	}
	c := Config{
		Token:   env["JARVIS_TOKEN"],
		Listen:  env["JARVIS_LISTEN"],
		Bin:     env["CLAUDE_BIN"],
		WorkDir: env["CLAUDE_WORKDIR"],
		Timeout: 5 * time.Minute,
	}
	if listen != "" {
		c.Listen = listen
	}
	if len(c.Token) < minToken {
		return Config{}, errShortToken
	}
	if err := checkListen(c.Listen); err != nil {
		return Config{}, err
	}
	if !filepath.IsAbs(c.Bin) {
		return Config{}, errors.New("CLAUDE_BIN phải là đường dẫn tuyệt đối")
	}
	if _, err := os.Stat(c.Bin); err != nil {
		return Config{}, fmt.Errorf("CLAUDE_BIN: %w", err)
	}
	if !filepath.IsAbs(c.WorkDir) {
		return Config{}, errors.New("CLAUDE_WORKDIR phải là đường dẫn tuyệt đối")
	}
	if st, err := os.Stat(c.WorkDir); err != nil || !st.IsDir() {
		return Config{}, fmt.Errorf("CLAUDE_WORKDIR không phải thư mục: %s", c.WorkDir)
	}
	if v := env["CLAUDE_TIMEOUT"]; v != "" {
		if c.Timeout, err = time.ParseDuration(v); err != nil || c.Timeout <= 0 {
			return Config{}, fmt.Errorf("CLAUDE_TIMEOUT không hợp lệ: %q", v)
		}
	}
	return c, nil
}

// checkListen chỉ cho nghe trên IP Tailscale hoặc localhost, để không lộ server ra mạng khác.
func checkListen(s string) error {
	ap, err := netip.ParseAddrPort(s)
	if err != nil {
		return fmt.Errorf("JARVIS_LISTEN phải có dạng IP:cổng: %w", err)
	}
	if ap.Addr().IsLoopback() {
		return nil
	}
	for _, n := range tailscaleNets {
		if n.Contains(ap.Addr()) {
			return nil
		}
	}
	return fmt.Errorf("JARVIS_LISTEN %s không phải IP Tailscale hoặc localhost", ap.Addr())
}

func readEnvFile(path string) (map[string]string, error) {
	f, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer f.Close()
	env := map[string]string{}
	sc := bufio.NewScanner(f)
	for sc.Scan() {
		line := strings.TrimSpace(sc.Text())
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		k, v, ok := strings.Cut(line, "=")
		if !ok {
			return nil, fmt.Errorf("%s: dòng thiếu dấu =", path)
		}
		env[strings.TrimSpace(k)] = strings.Trim(strings.TrimSpace(v), `"'`)
	}
	return env, sc.Err()
}
