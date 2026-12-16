package main

import (
	"encoding/json"
	"strings"
)

// Không bao giờ được làm, kể cả khi người dùng đồng ý qua điện thoại.
var denyRules = []string{
	"Bash(sudo *)", "Bash(su *)", "Bash(pkexec *)", "Bash(doas *)",
	"Read(**/.env)", "Read(**/.env.*)", "Read(**/*.jks)", "Read(**/*.keystore)", "Read(**/keystore.properties)",
	"Read(~/.ssh/**)", "Read(~/.gnupg/**)", "Read(~/.aws/**)", "Read(~/.local/share/keyrings/**)",
	"Read(~/.claude/.credentials.json)", "Read(~/.config/google-chrome/**)",
	"Edit(**/.env)", "Edit(~/.ssh/**)", "Edit(~/.claude/**)", "Edit(~/.bashrc)", "Edit(~/.profile)",
	"Edit(~/Documents/DATN/**)", // đồ án, dự án này không được đụng vào
}

// Khó hoàn tác hoặc ảnh hưởng ra ngoài: bị chặn cho tới khi người dùng nói "đồng ý".
var askCommands = []string{
	"rm", "rmdir", "unlink", "shred", "truncate", "dd", "gio trash", "find * -delete", "find * -exec",
	"kill", "pkill", "killall",
	"shutdown", "poweroff", "reboot", "halt", "systemctl", "loginctl", "gnome-session-quit",
	"apt", "apt-get", "snap", "flatpak", "dpkg",
	"git push", "git reset", "git clean", "git restore", "git checkout", "git branch -D", "gh",
	"docker rm", "docker rmi", "docker stop", "docker volume", "docker system", "docker compose down",
	"ssh", "scp", "rsync", "crontab", "chmod", "chown", "tailscale",
}

// settingsJSON tạo phần quyền cho một lượt chạy. approved chỉ bỏ nhóm phải hỏi, nhóm cấm vẫn giữ.
func settingsJSON(approved bool) string {
	perms := map[string][]string{"deny": denyRules}
	if !approved {
		var ask []string
		for _, c := range askCommands {
			ask = append(ask, "Bash("+c+")", "Bash("+c+" *)")
		}
		perms["ask"] = ask
	}
	b, err := json.Marshal(map[string]any{"permissions": perms})
	if err != nil {
		panic(err) // chỉ gồm chuỗi cố định nên không xảy ra
	}
	return string(b)
}

// isApproval chỉ nhận câu ngắn, rõ ràng có chữ "đồng ý" và không có ý phủ định.
func isApproval(text string) bool {
	words := strings.FieldsFunc(strings.ToLower(text), func(r rune) bool { return strings.ContainsRune(" .,!?", r) })
	if len(words) > 6 {
		return false
	}
	for _, w := range words {
		switch w {
		case "không", "chưa", "đừng", "khoan", "hủy", "huỷ", "thôi":
			return false
		}
	}
	return strings.Contains(" "+strings.Join(words, " ")+" ", " đồng ý ")
}
