#!/usr/bin/env bash
# Installs and starts the systemd timers for backups, as root: the nightly base backup, the backup status every five
# minutes and the weekly restore drill. Running it again updates them.
#
#   sudo deploy/scripts/install-timers.sh
#   systemctl list-timers 'quick-commerce-*'
set -euo pipefail
source "$(dirname "$0")/lib.sh"

for unit in "$deploy_dir"/systemd/*.service "$deploy_dir"/systemd/*.timer; do
    sed "s|@DEPLOY_DIR@|$deploy_dir|g" "$unit" > "/etc/systemd/system/$(basename "$unit")"
done
mkdir -p "$(setting METRICS_DIR /var/lib/quick-commerce/metrics)"
systemctl daemon-reload
systemctl enable --now quick-commerce-backup.timer quick-commerce-backup-status.timer quick-commerce-restore-drill.timer
systemctl list-timers 'quick-commerce-*'
