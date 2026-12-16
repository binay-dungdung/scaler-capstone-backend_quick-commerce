# Postgres 16 with WAL-G, for production (deploy/compose.yaml). WAL-G copies every finished WAL segment to object
# storage as Postgres writes it (archive_command) and takes the nightly base backups, so the database can be restored
# to any second between the oldest kept base backup and the last archived segment. Both are compressed and encrypted
# before they leave the machine.
#
#   docker build -t quick-commerce/postgres deploy/postgres
#
# The Debian image, not Alpine: WAL-G's release binaries are built against glibc. Base image and binaries are pinned
# (digest and SHA-256), as the servers' are.
ARG BASE_IMAGE=postgres:16.16-trixie@sha256:ce81150802644ddfac1db4da9e63be6f2a3818aa6ee98a7a28838aeea65dc37a

# Downloads the WAL-G release for the target platform and refuses it unless its checksum is the pinned one. A stage
# of its own, so the archives never reach the final image.
FROM ${BASE_IMAGE} AS wal-g
ARG TARGETARCH
ARG WALG_VERSION=v3.0.11
ARG WALG_SHA256_AMD64=65eecbed22e33dfa66f84b251f7dd3c7a7c78735acb26e5cc37903319973e856
ARG WALG_SHA256_ARM64=2bccb619ea173e3ea5d9d736907ee5af3194ba07a2ee4bc546af767f2c4ca64c
ADD https://github.com/wal-g/wal-g/releases/download/${WALG_VERSION}/wal-g-pg-24.04-amd64.tar.gz /tmp/amd64.tar.gz
ADD https://github.com/wal-g/wal-g/releases/download/${WALG_VERSION}/wal-g-pg-24.04-aarch64.tar.gz /tmp/arm64.tar.gz
RUN set -eu; \
    arch="${TARGETARCH:-amd64}"; \
    case "$arch" in \
        amd64) sha="${WALG_SHA256_AMD64}"; name=wal-g-pg-24.04-amd64 ;; \
        arm64) sha="${WALG_SHA256_ARM64}"; name=wal-g-pg-24.04-aarch64 ;; \
        *) echo "no WAL-G build for $arch" >&2; exit 1 ;; \
    esac; \
    echo "$sha  /tmp/$arch.tar.gz" | sha256sum -c -; \
    tar -xzf "/tmp/$arch.tar.gz" -C /tmp; \
    install -m 0755 "/tmp/$name" /usr/local/bin/wal-g; \
    /usr/local/bin/wal-g --version

FROM ${BASE_IMAGE}

LABEL org.opencontainers.image.title="quick-commerce-postgres" \
      org.opencontainers.image.source="https://github.com/binay-dungdung/scaler-capstone-backend_quick-commerce" \
      org.opencontainers.image.licenses="UNLICENSED"

COPY --from=wal-g /usr/local/bin/wal-g /usr/local/bin/wal-g
COPY --chmod=0755 wal-g-env.sh /usr/local/bin/wal-g-env
COPY --chmod=0755 restore-data-dir.sh /usr/local/bin/restore-data-dir
COPY --chmod=0755 backup-status.sh /usr/local/bin/backup-status
COPY --chmod=0755 initdb/ /docker-entrypoint-initdb.d/
