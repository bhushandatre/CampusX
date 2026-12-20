#!/bin/bash
# EC2 user data (runs once as root on first boot, Amazon Linux 2023).
# Installs Docker + Compose plugin and adds a 2 GB swap file so Kafka + MySQL + the app fit in 1-2 GB RAM.
set -euxo pipefail

dnf install -y docker git
systemctl enable --now docker
usermod -aG docker ec2-user

mkdir -p /usr/local/lib/docker/cli-plugins
curl -fsSL "https://github.com/docker/compose/releases/latest/download/docker-compose-linux-$(uname -m)" \
  -o /usr/local/lib/docker/cli-plugins/docker-compose
chmod +x /usr/local/lib/docker/cli-plugins/docker-compose

if [ ! -f /swapfile ]; then
  dd if=/dev/zero of=/swapfile bs=1M count=2048
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  echo '/swapfile swap swap defaults 0 0' >> /etc/fstab
fi

mkdir -p /home/ec2-user/campusx
chown ec2-user:ec2-user /home/ec2-user/campusx
