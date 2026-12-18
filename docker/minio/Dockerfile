FROM golang:1.25-alpine AS build

# MinIO RELEASE.2025-10-15T17-29-55Z. Limit parallel compilation on Docker Desktop.
RUN --mount=type=cache,target=/go/pkg/mod \
    --mount=type=cache,target=/root/.cache/go-build \
    CGO_ENABLED=0 GOMEMLIMIT=800MiB go install -p 2 -trimpath -ldflags="-s -w" \
    github.com/minio/minio@v0.0.0-20251015172955-9e49d5e7a648

FROM alpine:3.22
COPY --from=build /go/bin/minio /usr/local/bin/minio
ENTRYPOINT ["/usr/local/bin/minio"]
