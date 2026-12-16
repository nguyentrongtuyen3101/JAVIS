#!/bin/bash
# Cài nút Jarvis vào danh sách ứng dụng. Không cần sudo, không tự chạy khi đăng nhập.
# Gỡ: ./install.sh --remove
set -e
here=$(dirname "$(readlink -f "$0")")
server=$(dirname "$here")/server
units=~/.config/systemd/user
app=~/.local/share/applications/jarvis.desktop

if [ "$1" = --remove ]; then
  systemctl --user stop jarvis.service 2>/dev/null || true
  rm -f "$units/jarvis.service" "$units/jarvis-awake.service" "$app"
  systemctl --user daemon-reload
  echo "Đã gỡ nút Jarvis."
  exit
fi

(cd "$server" && go build -o jarvis-server .)
mkdir -p "$units" "$(dirname "$app")"

# KillMode=process: tắt Jarvis không đóng các ứng dụng nó đã mở. Server tự dừng Claude khi tắt.
cat > "$units/jarvis.service" <<UNIT
[Unit]
Description=Jarvis: phần điều khiển PC
PartOf=graphical-session.target
Wants=jarvis-awake.service

[Service]
WorkingDirectory=$server
ExecStart=$server/jarvis-server -listen 127.0.0.1:8788
KillMode=process
TimeoutStopSec=15
Restart=on-failure
RestartSec=3
UNIT

cat > "$units/jarvis-awake.service" <<UNIT
[Unit]
Description=Jarvis: giữ máy không tự khoá màn hình
BindsTo=jarvis.service
After=jarvis.service

[Service]
ExecStart=/usr/bin/gnome-session-inhibit --inhibit idle --inhibit-only
UNIT

cat > "$app" <<DESKTOP
[Desktop Entry]
Type=Application
Name=Jarvis
Comment=Bật hoặc tắt phần điều khiển PC bằng giọng nói
Exec="$here/jarvis-toggle.sh"
Icon=$here/jarvis.png
Terminal=false
Categories=Utility;
DESKTOP
systemctl --user daemon-reload
echo "Đã cài. Bấm phím Super, gõ Jarvis."
