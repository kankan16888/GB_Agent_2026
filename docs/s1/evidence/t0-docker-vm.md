# Docker 运行环境（VirtualBox Linux 虚拟机）

## 背景

本机 Windows 11 镜像被裁剪，缺少 `VirtualMachinePlatform`、Hyper-V 与 WSL 组件（`docs/s1/evidence/t0-docker-install.md`、`t0-wsl-install.txt`），Docker Desktop、WSL2、Testcontainers 均无法在本机原生运行。修改方案：用 VirtualBox 运行一台 Debian 13 虚拟机，在虚拟机内运行 Docker Engine，Windows 通过 VirtualBox NAT 端口转发访问。

## 组成

| 项 | 值 |
| --- | --- |
| 虚拟化 | Oracle VirtualBox 7.2.22 |
| 虚拟机 | `cdagent-docker`（headless），2 vCPU / 3 GB / 20 GB |
| 客户机 | Debian GNU/Linux 13.8 (trixie) |
| Docker | 26.1.5+dfsg1（Debian `docker.io` 包），存储驱动 `overlay2` |
| 网络 | 仅 NAT（`enp0s3`，10.0.2.15），无桥接/仅主机网卡 |
| 镜像加速 | `docker.m.daocloud.io`、`docker.1ms.run`、`dockerproxy.net` |
| Docker API | guest `0.0.0.0:2375` → Windows `127.0.0.1:2375` |
| SSH | guest 22 → Windows `127.0.0.1:2222`（仅运维用） |
| Compose 数据库 | guest 55432 → Windows `127.0.0.1:55433` |

## 安全限制

- Docker API 无 TLS，因此只允许 VirtualBox NAT 网段访问：`iptables -I INPUT -p tcp --dport 2375 ! -s 10.0.2.0/24 -j DROP`。
- 规则由 `docker-api-firewall.service` 在每次启动后重建，避免 docker 重启后丢失。
- API 只在 Windows 回环地址 `127.0.0.1` 上转发，不对局域网开放。
- 虚拟机不使用桥接网卡，避免把容器端口暴露到物理局域网。

## 使用方式

```powershell
# 启动虚拟机，等待约 60 秒让 docker 服务就绪
& 'C:\Program Files\Oracle\VirtualBox\VBoxManage.exe' startvm cdagent-docker --type headless

# 关闭虚拟机
& 'C:\Program Files\Oracle\VirtualBox\VBoxManage.exe' controlvm cdagent-docker acpipowerbutton
```

Windows 用户环境已设置 `DOCKER_HOST=tcp://127.0.0.1:2375`，并把 `C:\Program Files\Docker\Docker\resources\bin` 加入用户 PATH。

## Compose 说明

远端（虚拟机）文件系统与仓库不共享，`infra/docker-compose.yml` 里的 `./db/init` 绑定挂载无法直接使用。通过附加覆盖文件解决：

```powershell
docker compose -f infra/docker-compose.yml -f infra/docker-compose.vm.yml --env-file infra/.env up -d postgres
```

`docker-compose.vm.yml` 把挂载源改为虚拟机内 `/opt/cdagent/db-init`（已从 `infra/db/init` 复制），并把发布的数据库端口改为 `0.0.0.0:55432` 以便 NAT 转发。主 compose 文件保持原样，供标准 Docker 主机使用。

## 已确认结果

- `docker version`：server 26.1.5+dfsg1，`docker info`：Debian 13、overlay2，见 `final-docker-engine.txt`。
- `docker compose ... config --quiet`：退出码 0，见 `final-compose-config.txt`。
- `docker compose ... up -d postgres`：容器 `healthy`；初始化脚本生效，`cdagent_app`、`cdagent_migrator` 角色存在；Windows 侧 `127.0.0.1:55433` 可连通，见 `final-compose-up.txt`。
- 重启虚拟机后 docker 自动启动，镜像保留，`docker version` 可用。

## 仍未解决

- Docker Desktop / WSL2 / Hyper-V 依赖的 Windows 组件在本镜像上不存在，无法安装；如需原生 Docker，需要完整 Windows 镜像或重新置备系统。
- Testcontainers 需要访问容器随机发布的端口，NAT 端口转发不能覆盖随机端口，因此 Testcontainers 路径仍为 `BLOCKED`；集成测试继续使用原生 PostgreSQL 16 作为替代验证。
- 本文件中不记录任何口令、密钥或连接串。
