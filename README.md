# API Gateway

External API: `/api/auth`, `/api/users`, `/api/cards`, `/api/orders`, `/api/items`, `/api/payments`.
Port: 8080. Local User/Auth/Order/Payment ports: 8081/8082/8083/8084.
All downstream services use the same `/api/...` paths; there are no path rewrites.
POST login/register/refresh do not require an access token. Refresh validates its token in Auth.
Protected routes validate RS256 signatures using Auth JWKS, issuer, audience and access-token claims.
`X-Registration-Key` is stripped from forwarded external requests.

The full Compose stack and Minikube manifests are in the sibling `java-advanced-infrastructure` repository.
See its README for startup, secrets, migration and verification. Remove the old gateway Compose file.

Run `./mvnw clean verify` (Windows: `.\mvnw.cmd clean verify`).
Use `local` profile for IDE startup, `docker` for the integrated stack.
