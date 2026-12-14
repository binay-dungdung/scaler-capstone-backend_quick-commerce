#!/usr/bin/env bash
# Writes the secret files compose.yaml hands to the containers, once per machine. Files that exist are kept, so
# running it again changes nothing.
#
#   docker/create-secrets.sh                 # into ~/.scaler-capstone/docker-secrets
#   SECRETS_DIR=/some/dir docker/create-secrets.sh
#
# The folder is readable by you alone (700). The files in it are 644, because the containers run as other users
# (postgres, uid 10001) and read them through the mount, which ignores the folder's permissions.
set -euo pipefail

dir="${SECRETS_DIR:-$HOME/.scaler-capstone/docker-secrets}"
mkdir -p "$dir"
chmod 700 "$dir"
umask 022

create() {
    local name="$1"
    shift
    if [[ -s "$dir/$name" ]]; then
        echo "kept    $dir/$name"
    else
        "$@" > "$dir/$name.tmp"
        mv "$dir/$name.tmp" "$dir/$name"
        echo "created $dir/$name"
    fi
}

create db-password openssl rand -hex 24
create jwt-private.pem openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048
create otp-secret openssl rand -hex 32
create payment-webhook-secret openssl rand -hex 32
chmod 644 "$dir"/*
