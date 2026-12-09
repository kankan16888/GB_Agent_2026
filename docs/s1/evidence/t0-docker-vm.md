# Docker 运行环境（局域网 Rocky Linux 主机）

## 背景

Windows 本机镜像缺少 `VirtualMachinePlatform`、Hyper-V 与 WSL 组件（见 `t0-docker-install.md`、`t0-wsl-install.txt`），Docker Desktop 与 WSL2 无法安装。方案改为在局域网内单独准备一台 Linux 主机运行 Docker Engine，Windows 通过 TCP 访问，不再在本机嵌套虚拟机。

## 主机

| 项 | 值 |
| --- | --- |
| 地址 | `192.168.1.202` |
| 系统 | Rocky Linux 9.8 (Blue Onyx) minimal，x86_64 |
| 资源 | 8 GB 内存，根分区 48 GB（可用 46 GB） |
| Docker | 29.10.1（docker-ce，Aliyun docker-ce 源） |
| Compose | docker-compose-plugin 5.8.1 |
| SELinux | `Enforcing` |
| firewalld | 运行中，开放 `2375/tcp` |
| 镜像加速 | `docker.m.daocloud.io`、`docker.1ms.run`、`dockerproxy.net` |
| 访问方式 | Windows `DOCKER_HOST=tcp://192.168.1.202:2375` |

## 安装要点

- `dnf install -y dnf-plugins-core`，添加 `https://mirrors.aliyun.com/docker-ce/linux/centos/docker-ce.repo`，安装 `docker-ce docker-ce-cli containerd.io docker-compose-plugin`。
- 添加 `/etc/systemd/system/docker.service.d/tcp.conf`，把守护进程改为 `-H unix:///var/run/docker.sock -H tcp://0.0.0.0:2375`，并禁用 `docker.socket`。
- `daemon.json` 仅配置 `registry-mirrors`。
- firewalld 放行 `2375/tcp`。

## 安全说明

- 按当前要求，`2375` 未按来源 IP 限制，局域网内可访问无 TLS 的 Docker API，属于**已接受的开发环境风险**。接入共享或不可信网络前，应改为仅允许开发机 IP，或启用 TLS 证书。
- 本文件不记录口令、密钥或连接串。

## SELinux 与绑定挂载

主机的 SELinux 为 `Enforcing`。远端主机与 Windows 不共享文件系统，Compose 需附加 `infra/docker-compose.vm.yml`：

- 先把 `infra/db/init` 复制到主机 `/opt/cdagent/db-init`；
- 覆盖文件把挂载改为 `/opt/cdagent/db-init:/docker-entrypoint-initdb.d:ro,z`，`z` 标签保证容器可读；
- 端口改为 `0.0.0.0:55432`，Windows 直接访问 `192.168.1.202:55432`。

```powershell
docker compose -f infra/docker-compose.yml -f infra/docker-compose.vm.yml --env-file infra/.env up -d postgres
```

## 已确认结果

- `docker version`：server 29.10.1；`docker info`：Rocky Linux 9.8、overlayfs，见 `final-docker-engine.txt`。
- `docker compose ... config --quiet`：退出码 0，见 `final-compose-config.txt`。
- `docker compose ... up -d postgres`：容器 `healthy`；初始化脚本生效，`cdagent_app`、`cdagent_migrator` 角色存在；Windows 访问 `192.168.1.202:55432` 连通，见 `final-compose-up.txt`。
- Testcontainers：`SchemaSmokeTest` 在容器化 PostgreSQL 上通过，Flyway V1–V4 全部应用；全量 `mvn verify` 结果见 `final-testcontainers.txt`。

## 兼容性修正

Docker 29 的最低 API 版本为 1.40，原 Testcontainers 1.20.4 使用的客户端 API 过旧，报 “Could not find a valid Docker environment”。已将 `backend/pom.xml` 的 `testcontainers.version` 升级到 1.21.4。

## 环境侧改动（不属于仓库）

- Windows 用户环境变量：`DOCKER_HOST=tcp://192.168.1.202:2375`。
- Windows 用户 Maven 配置 `~/.m2/settings.xml` 增加 Aliyun central 镜像，解决 Maven Central 依赖下载卡住的问题。
- 之前的本机 VirtualBox 嵌套虚拟机已弃用并删除。

## 仍未解决

- Docker Desktop / WSL2 / Hyper-V 依赖的 Windows 组件在本镜像上不存在；如需原生 Docker，需要完整 Windows 镜像或重新置备系统。
- CI 首跑仍为 `BLOCKED`（未推送远端）。
