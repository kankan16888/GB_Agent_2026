# S1-T0 Docker 安装与嵌套虚拟化阻塞记录

日期：2026-12-08（Asia/Shanghai）

## 结论

Docker Desktop 未能启动，状态 `BLOCKED`，原因为 VMware 宿主机未向虚机暴露嵌套虚拟化。该阻塞不是安装命令或安装包问题。

## 已执行

```powershell
winget install --id Docker.DockerDesktop -e --source winget --accept-package-agreements --accept-source-agreements --silent
```

结果：安装包下载与哈希校验成功，安装器退出码 `1`。

## 诊断

| 检查项 | 结果 |
|---|---|
| 当前进程是否管理员 | `True` |
| Windows 版本 | Windows 11 专业版 `10.0.26200` |
| 虚拟化厂商/型号 | `VMware, Inc.` / `VMware20,1` |
| HypervisorPresent | `True`（当前系统是 VMware 虚机） |
| VirtualizationFirmwareEnabled | `False` |
| SecondLevelAddressTranslationExtensions（SLAT） | `False` |
| `wsl.exe` | 不存在 |
| `vmcompute` 服务 | 不存在 |
| Docker Desktop 文件 | 已安装，`4.102.0.247973` |
| `docker.exe --version` | `Docker version 29.10.1, build c48360f` |
| Docker Desktop 安装日志 | `C:\Users\Administrator\AppData\Local\Docker\log\host\Docker Desktop Installer.exe.log` |

安装日志关键行：

```
running "Docker Desktop Installer.exe" [install ... --quiet --accept-license --backend=wsl-2 ...]
installer exited with status 1
```

## 根因

Docker Desktop 默认使用 WSL2 后端，而 WSL2 依赖 `VirtualMachinePlatform` / Hyper-V 与 CPU 虚拟化扩展。当前虚机未获得 VT-x/EPT（`VirtualizationFirmwareEnabled=False`、`SLAT=False`），因此 WSL2 与 Docker 引擎均无法运行。

## 解除条件

在 VMware 宿主机为该虚机开启嵌套虚拟化，并完全关机后重新开机：

- Workstation/Player：设置 → 处理器 → 勾选“虚拟化 Intel VT-x/EPT 或 AMD-V/RVI”。
- ESXi/vSphere：编辑设置 → CPU → 勾选“向客户机操作系统公开硬件辅助虚拟化”；必要时设置 `vhv.enable = TRUE`。

## 恢复后的验证顺序

1. 复查 `VirtualizationFirmwareEnabled` 与 SLAT。
2. 安装 WSL2 与虚拟机平台（`wsl --install --no-distribution` 或 `winget install --id Microsoft.WSL`），按提示重启。
3. 启动 Docker Desktop，验证 `docker info` 与 `docker compose version`。
4. 将本文件状态更新为 `PASS` 后再开始 S1-T1。

## 2026-12-09 宿主机开启嵌套虚拟化后的复查

虚拟化已生效：

| 检查项 | 结果 |
|---|---|
| VirtualizationFirmwareEnabled | `True` |
| SecondLevelAddressTranslationExtensions（SLAT） | `True` |

但该 Windows 镜像缺少虚拟化组件包：

| 检查项 | 结果 |
|---|---|
| `dism /online /enable-feature /featurename:VirtualMachinePlatform` | `Error: 0x800f080c`，功能名未知 |
| `dism /online /enable-feature /featurename:Microsoft-Windows-Subsystem-Linux` | `Error: 0x800f080c`，功能名未知 |
| DISM 功能列表中的 Virtual/Hyper/Linux 相关项 | 仅 `MSMQ-Container`，无虚拟机平台、Hyper-V、WSL |
| `C:\Windows\System32\vmcompute.exe` | 不存在 |
| `vmcompute` 服务 | 不存在 |
| WSL Store 包 | 已安装 `MicrosoftCorporationII.WindowsSubsystemForLinux 3.0.5.0` |
| `wsl.exe --version` | 退出码 `-1073741515`（`0xC0000135`，缺少依赖 DLL） |

结论：嵌套虚拟化已不是瓶颈；当前镜像是裁剪过的 Windows 11（`10.0.26200.7309`），缺失 `VirtualMachinePlatform` 与 WSL 系统组件，无法通过 DISM 启用。Docker Desktop 仍然 `BLOCKED`。

## 可选解除路径

1. 使用匹配版本的 Windows 11 官方镜像做就地修复/升级，补齐可选功能后再启用虚拟机平台；成本高且有重启风险。
2. 改用原生 PostgreSQL 16（Windows 安装包或 winget），S1 用真实 PG 验证 Flyway/RLS/审计，Compose 与 Testcontainers 记 `BLOCKED`。
3. 使用远程 PostgreSQL 16 实例或换一台具备 Docker 的机器。
