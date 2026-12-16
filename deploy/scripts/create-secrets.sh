#!/usr/bin/env bash
# Writes the secret files deploy/compose.yaml hands to the containers, once per server, as root. Files that exist are
# kept, so running it again changes nothing. Random values are made here; the provider keys are created empty for
# you to fill in (an empty file is fine for a provider that is switched off in deploy/.env).
#
#   sudo deploy/scripts/create-secrets.sh             # into SECRETS_DIR from deploy/.env (/etc/quick-commerce/secrets)
#
# The folder is readable by root alone (700). The files in it are 644, because the containers run as other users
# (postgres, uid 10001, grafana) and read them through the mount, which ignores the folder's permissions.
set -euo pipefail
source "$(dirname "$0")/lib.sh"

dir="$(setting SECRETS_DIR /etc/quick-commerce/secrets)"
mkdir -p "$dir"
chmod 700 "$dir"
umask 022

create() {
    local name="$1"
    shift
    if [[ -e "$dir/$name" ]]; then
        echo "kept    $dir/$name"
    else
        "$@" > "$dir/$name.tmp"
        mv "$dir/$name.tmp" "$dir/$name"
        echo "created $dir/$name"
    fi
}

# Made here
create postgres-password openssl rand -hex 24
create db-password openssl rand -hex 24
create redis-password openssl rand -hex 24
create elasticsearch-password openssl rand -hex 24
create grafana-admin-password openssl rand -hex 16
create jwt-private.pem openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048
create otp-secret openssl rand -hex 32
create payment-webhook-secret openssl rand -hex 32
# 32 random bytes as hex (WALG_LIBSODIUM_KEY_TRANSFORM=hex): every backup is encrypted with it before upload
create backup-encryption-key openssl rand -hex 32

# Filled in by you, from the providers
create backup-access-key-id true
create backup-secret-access-key true
create mail-password true
create razorpay-key-secret true
create razorpay-webhook-secret true
create stripe-secret-key true
create stripe-webhook-secret true
create twilio-auth-token true

chmod 644 "$dir"/*

cat <<NOTE

Fill in the provider keys that are switched on in deploy/.env (empty files above), for example:
  printf '%s' 'the-key' | sudo tee $dir/backup-secret-access-key > /dev/null

Copy the whole folder somewhere off this server now (a password manager or a vault), and again after you
change a file in it. The backups can't be read without backup-encryption-key, a restored database only lets
the servers in with the db-password it was backed up with, and a lost server takes this copy with it.
NOTE
