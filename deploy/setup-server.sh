#!/usr/bin/env bash
# Prepares a new server with Debian 13. Can be run again, existing passwords are kept.
# Copy deploy/ and scripts/download-segments.sh into one directory on the server, then run as root:
#   DOMAIN=wegelust.de ADMIN_KEY="ssh-ed25519 ..." DEPLOY_KEY="ssh-ed25519 ..." ./setup-server.sh
# ADMIN_KEY is for the person who looks after the server (user "admin", with sudo), DEPLOY_KEY for the GitHub Action.
set -euo pipefail

: "${DOMAIN:?}" "${ADMIN_KEY:?}" "${DEPLOY_KEY:?}"
target=/opt/wegelust
source="$(cd "$(dirname "$0")" && pwd)"
if [ "$(id -u)" -ne 0 ]; then echo "Has to run as root" >&2; exit 1; fi

# A mistake here would lock everybody out.
check_key() {
  local file
  file="$(mktemp)"
  printf '%s\n' "$2" > "$file"
  if [ "$(wc -l < "$file")" -ne 1 ] || ! ssh-keygen -l -f "$file" > /dev/null 2>&1; then
    echo "$1 is not a public SSH key" >&2
    exit 1
  fi
  rm "$file"
}
check_key ADMIN_KEY "$ADMIN_KEY"
check_key DEPLOY_KEY "$DEPLOY_KEY"
if [ "$(echo "$ADMIN_KEY" | cut -d' ' -f2)" = "$(echo "$DEPLOY_KEY" | cut -d' ' -f2)" ]; then
  echo "ADMIN_KEY and DEPLOY_KEY have to be different" >&2
  exit 1
fi

export DEBIAN_FRONTEND=noninteractive
apt-get update -q
apt-get install -y -q ca-certificates curl nftables openssl rsync sudo unattended-upgrades

echo "Docker"
if ! command -v docker > /dev/null; then
  install -m 755 -d /etc/apt/keyrings
  curl -fsSL https://download.docker.com/linux/debian/gpg -o /etc/apt/keyrings/docker.asc
  # shellcheck source=/dev/null
  codename="$(. /etc/os-release && echo "$VERSION_CODENAME")"
  echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/debian $codename stable" \
    > /etc/apt/sources.list.d/docker.list
  apt-get update -q
  apt-get install -y -q docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
fi

echo "Security updates"
cat > /etc/apt/apt.conf.d/20auto-upgrades <<'CONF'
APT::Periodic::Update-Package-Lists "1";
APT::Periodic::Unattended-Upgrade "1";
CONF
cat > /etc/apt/apt.conf.d/52wegelust <<'CONF'
// In addition to those of Debian. Restarts the containers.
Unattended-Upgrade::Origins-Pattern { "origin=Docker"; };
// Updates of the kernel only work after a restart.
Unattended-Upgrade::Automatic-Reboot "true";
Unattended-Upgrade::Automatic-Reboot-Time "04:30";
CONF

echo "Swap"
if [ ! -f /swapfile ]; then
  fallocate -l 4G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  echo "/swapfile none swap sw 0 0" >> /etc/fstab
  swapon /swapfile
fi
echo "vm.swappiness = 10" > /etc/sysctl.d/90-wegelust.conf
sysctl -q -p /etc/sysctl.d/90-wegelust.conf

echo "Logs"
install -D -m 644 "$source/journald.conf" /etc/systemd/journald.conf.d/wegelust.conf
systemctl restart systemd-journald

echo "Users"
add_user() {
  local name="$1" key="$2"
  id "$name" > /dev/null 2>&1 || useradd --create-home --shell /bin/bash "$name"
  install -d -m 700 -o "$name" -g "$name" "/home/$name/.ssh"
  printf '%s\n' "$key" > "/home/$name/.ssh/authorized_keys"
  chown "$name:$name" "/home/$name/.ssh/authorized_keys"
  chmod 600 "/home/$name/.ssh/authorized_keys"
}
add_user admin "$ADMIN_KEY"
# There is no password to ask for, the key is the only way in.
echo "admin ALL=(ALL) NOPASSWD: ALL" > /etc/sudoers.d/admin
chmod 440 /etc/sudoers.d/admin
add_user deploy "$DEPLOY_KEY"
# Whoever may use Docker, controls the server.
usermod -aG docker deploy
usermod -aG docker admin

echo "SSH"
cat > /etc/ssh/sshd_config.d/10-wegelust.conf <<'CONF'
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin prohibit-password
AllowUsers root admin deploy
X11Forwarding no
CONF
sshd -t
systemctl reload ssh

echo "Firewall"
# Not /etc/nftables.conf with its service: that one also removes the rules of Docker when it is restarted.
# Ports published by Docker do not pass this chain, only Caddy has some.
cat > /etc/wegelust-firewall.nft <<'CONF'
table inet wegelust
delete table inet wegelust
table inet wegelust {
  chain input {
    type filter hook input priority filter; policy drop;
    ct state established,related accept
    ct state invalid drop
    iif lo accept
    meta l4proto { icmp, ipv6-icmp } accept
    udp dport 546 accept comment "DHCPv6"
    tcp dport { 22, 80, 443 } accept
    udp dport 443 accept
  }
}
CONF
nft --check --file /etc/wegelust-firewall.nft
cat > /etc/systemd/system/wegelust-firewall.service <<'CONF'
[Unit]
Description=Firewall of Wegelust
DefaultDependencies=no
After=local-fs.target
Before=network-pre.target shutdown.target
Wants=network-pre.target
Conflicts=shutdown.target

[Service]
Type=oneshot
RemainAfterExit=yes
ExecStart=/usr/sbin/nft --file /etc/wegelust-firewall.nft

[Install]
WantedBy=multi-user.target
CONF
systemctl daemon-reload
systemctl enable wegelust-firewall.service
# also applies changes when the script is run again
systemctl restart wegelust-firewall.service

echo "Wegelust"
install -d -m 750 -o deploy -g docker "$target"
# BRouter reads them as another user
install -d -m 755 -o deploy -g docker "$target/segments4"
install -m 755 -o deploy -g docker "$source/download-segments.sh" "$target/download-segments.sh"
if [ ! -f "$target/.env" ]; then
  demo_password="$(openssl rand -hex 8)"
  (umask 077 && cat > "$target/.env" <<CONF
DOMAIN=$DOMAIN
POSTGRES_PASSWORD=$(openssl rand -hex 24)
WEGELUST_DEMO_USERNAME=demo
# Leave it empty to remove the demo account
WEGELUST_DEMO_PASSWORD=$demo_password
# For the legal notice and the privacy policy, in quotes. Nothing starts without the name and the email
WEGELUST_LEGAL_NAME=""
WEGELUST_LEGAL_EMAIL=""
WEGELUST_LEGAL_STREET=""
WEGELUST_LEGAL_CITY=""
# A page where visitors can give money for the server, for example at Ko-fi. Empty: nobody is asked
WEGELUST_SUPPORT_URL=
CONF
  )
fi
chown root:docker "$target/.env"
chmod 640 "$target/.env"
if [ ! -f "$target/site-password" ]; then
  site_password="$(openssl rand -hex 8)"
  # Cheap to check, otherwise wrong passwords would keep the server busy. This one is too long to be guessed.
  hash="$(docker run --rm caddy:2.11.9 caddy hash-password --bcrypt-cost 8 --plaintext "$site_password")"
  echo "wegelust $hash" > "$target/site-password"
  echo "Password for the whole site, it is only shown now: wegelust / $site_password"
fi
chown root:docker "$target/site-password"
# read by Caddy, which has no rights to read files of others
chmod 644 "$target/site-password"

echo "Monthly update of the segments"
cat > /etc/systemd/system/wegelust-segments.service <<CONF
[Unit]
Description=Download the segments of BRouter
Wants=network-online.target
After=network-online.target

[Service]
Type=oneshot
User=deploy
Environment=BROUTER_SEGMENTS_DIRECTORY=$target/segments4
ExecStart=$target/download-segments.sh --all
Nice=10
CONF
cat > /etc/systemd/system/wegelust-segments.timer <<'CONF'
[Unit]
Description=Update the segments of BRouter every month

[Timer]
OnCalendar=*-*-10 02:00
RandomizedDelaySec=3h
Persistent=true

[Install]
WantedBy=timers.target
CONF
systemctl daemon-reload
systemctl enable --now wegelust-segments.timer

cat <<INFO

Done. What is left:
- Add the host "wegelust" with the user admin to your SSH configuration and sign in with "ssh wegelust". Only if that works, keep root from signing in:
  echo "PermitRootLogin no" | sudo tee /etc/ssh/sshd_config.d/09-root.conf && sudo systemctl reload ssh
- Load the segments, that takes a while: systemctl start --no-block wegelust-segments
  Progress: journalctl -fu wegelust-segments
- Allow the server to read the images, with a token that can do nothing but read:packages:
  sudo -u deploy docker login ghcr.io
- Password of the demo account: sudo grep DEMO $target/.env
- Host key for the GitHub environment:
$(sed "s/^/  $DOMAIN /" /etc/ssh/ssh_host_ed25519_key.pub)
INFO
