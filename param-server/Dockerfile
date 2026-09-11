# 多阶段构建：编译阶段
FROM golang:1.21-alpine AS builder

WORKDIR /build
ENV GOPROXY=https://mirrors.aliyun.com/goproxy/,direct
ENV GOSUMDB=off

# 先复制依赖文件，利用 Docker 层缓存
COPY go.mod go.sum* ./
RUN go mod download || true

# 复制源码
COPY . .

# 下载依赖（go.mod 未含 go.sum 时生成）
RUN go mod tidy

# 静态编译，CGO_ENABLED=0 适配 scratch 镜像
ENV CGO_ENABLED=0 GOOS=linux GOARCH=amd64
RUN go build -ldflags="-s -w" -o param-server ./cmd/server

# --- 运行阶段：最小镜像 ---
FROM alpine:3.19

# 时区数据
RUN apk add --no-cache ca-certificates tzdata

WORKDIR /app

# 复制二进制和数据
COPY --from=builder /build/param-server /app/param-server
COPY --from=builder /build/data /app/data

# 数据卷：SQLite 持久化
VOLUME ["/app/data"]

EXPOSE 8000

ENTRYPOINT ["/app/param-server"]
CMD ["-addr=:8000", "-profiles=/app/data/profiles-database.json", "-countries=/app/data/countries.json", "-devices=/app/data/deviceinfo-sim-10000.json", "-db=/app/data/issued.db"]
