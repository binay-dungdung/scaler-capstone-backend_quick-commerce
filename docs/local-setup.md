# Local setup

## JWT signing key

The app signs access tokens with an RSA private key. The key never goes in the repo.

Generate it once per machine:

```
mkdir -p ~/.scaler-capstone/secrets && cd ~/.scaler-capstone/secrets
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private.pem
chmod 600 jwt-private.pem
```

Export it before starting the app (add it to `~/.zshrc` to keep it):

```
export IDENTITY_JWT_PRIVATE_KEY="$(cat ~/.scaler-capstone/secrets/jwt-private.pem)"
```

In IntelliJ, put the same variable in the run configuration's environment variables, because apps started from the Dock don't read `~/.zshrc`.

Tests don't need this key. They generate their own.