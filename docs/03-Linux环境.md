# Linux 环境（PRoot 加发行版的根文件系统）

> 2026-12-04 帮手五十八。这份文档记录「Linux 环境」验证下来的做法和结论；界面（首次引导里的选项、设置里的入口）另做。
> 实测的输出和脚本在帮手的目录 `~/.cache/litemiyu-android/h58/`（不进仓库）。

## 一、项目主人定的

- 「Linux 环境」是可选的：首次引导里问「是否安装 Linux 环境」，设置里也能装。Android 10 以下不管。
- 安装包里只带 PRoot（和它的 loader）；根文件系统在用户选了以后当场下载。
- 发行版是一张表、可以选、可以装不止一个，有一个「正在用的」（AI 的命令进哪一个）。默认、推荐 Ubuntu。

## 二、为什么这样能跑

Android 10 起应用不能 `execve` 自己数据目录里的文件（W^X），只能执行安装时解到 `nativeLibraryDir` 的文件。所以 PRoot 编成
`libproot.so`、它的 loader 编成 `libproot-loader.so`，和核心一样放进 `jniLibs`。PRoot 让根文件系统里的程序都先执行 loader，loader 再把
程序和它的动态链接器 `mmap` 进来（数据目录里的文件可以带执行权限地映射，只是不能直接 `execve`）。

实测（targetSdk 37，应用进程 `untrusted_app` 域，debug 包的 `DebugShellActivity` 里跑）：

| 系统 | 直接执行根文件系统里的 busybox | 经 PRoot |
|---|---|---|
| Android 17（API 37，模拟器 x86_64） | Permission denied | 通：sh、apk、python3、git |
| Android 13（API 33，模拟器 x86_64） | Permission denied | 通 |
| Android 10（API 29，模拟器 x86_64） | Permission denied | 通 |

`adb shell run-as` 跑的命令在 `runas_app` 域里，能执行数据目录里的文件，不能拿来验证。

## 三、PRoot 怎么编、怎么带

- 源码：termux/proot，提交和 talloc 的版本、校验值在 `tools/proot/pin`；`tools/build-proot.sh fetch|build`，`tools/fetch-proot.sh` 拷进 `jniLibs`
  和 `res/raw`（许可证原文）。
- 不嵌 loader（`PROOT_UNBUNDLE_LOADER`），运行时 `PROOT_LOADER` 指到 `nativeLibraryDir/libproot-loader.so`；`PROOT_TMP_DIR` 指到应用的缓存目录。
- 安装包多出来的（release，同一份代码带和不带 PRoot 各编一次）：arm64-v8a 141,037 字节，x86_64 147,519 字节；armeabi-v7a 没量，未压缩的两个文件
  是 286,292 + 17,796 字节（arm64 是 322,880 + 17,728）。

## 四、PRoot 的参数

`--kill-on-exit --link2symlink --sysvipc -L -0 -r <根> -w <工作目录> -b /dev -b /proc -b /sys -b /storage -b <应用 files> -b <应用缓存>
-b <根>/tmp:/dev/shm`，进去以后用 `/usr/bin/env -i` 只给 `PATH`、`HOME=/root`、`LANG=C.UTF-8`、`TMPDIR=/tmp`、`TERM`。拼法在
`linux/ProotCommand.kt`。各项的来由（实测）：

- `--link2symlink`：应用进程里 `link()` 一律被拒，dpkg、git、pip 建硬链接时由 PRoot 换成符号链接。
- `--sysvipc`：不加时 `shmget` 是 ENOSYS。`/dev/shm` 不绑时 Python 的 `multiprocessing.Pool` 报错。
- `-0`：假装 root，包管理器才肯装。
- `nativeLibraryDir` 的路径里有「=」（`/data/app/~~xxx==/…`）：不要写在 `env A=B …` 的后面，会被当成赋值。
- 没做的：`/proc/stat`、`/proc/loadavg`、`/proc/uptime`、`/proc/version` 应用读不了，`top`、`ps` 一类会坏；Termux 的 proot-distro 绑假的文件，
  下一趟照做。

## 五、装一个发行版（`linux/` 包，不依赖界面）

下载（断了能续、核对大小和 SHA-256）→ 解进 `<编号>.staging`（自己写的 tar 读取器；硬链接建不了就建指向第一份的相对符号链接；去掉 setuid、
setgid；目录补上自己的写权限，不然 Fedora 这类目录 555 的包装不了东西、也删不掉）→ 写 `/etc/resolv.conf`（系统用的 DNS）、`/etc/hosts`、
表里的文件 → 改名成 `<编号>` → 写装好的标记。表在 `assets/linux/distros.json`。

应用的安装代码在模拟器（API 37）上实测：装 Ubuntu 用 6 秒（下 35 MB 加解包），硬链接换成的符号链接（uutils 的 coreutils）能跑；
`apt-get update` 6.1 秒，装 python3、python3-venv、git 25.8 秒，共占 373 MB。每条命令经 PRoot 多约 9 ms（`/bin/true` 十次 0.14 秒，
系统的 `true` 十次 0.05 秒）。删掉以后不留东西；下载到一半应用被强行停掉，再装从断的地方接着下。

## 六、在后台

应用退到后台、又没有前台服务时，系统约 1 秒后把整个应用（连 PRoot 和它下面的程序）冻住（logcat 的 `freezing <pid>`），装到一半的
`apt-get` 停住不动，回到前台后接着跑完；冻住的 6 分钟里没有被杀。所以装环境、跑命令都要在前台服务里（核心跑一轮时已经有前台服务）。

## 七、发行版的对比（x86_64 模拟器上实测，2026-12-04）

| | Alpine 3.25 | Ubuntu 26.04.1 | Debian 13.8 slim | Arch 2026.12.01 | Fedora 45 |
|---|---|---|---|---|---|
| 下载 / 解开 | 3.7 MB / 11 MB | 35 MB / 126 MB | 30 MB / 96 MB | 128 MB / 746 MB | 73 MB / 251 MB |
| 头一次更新索引 | 1.5 秒、3 MB | 41 秒、30 MB | 2.0 秒、10 MB | 6 秒、9 MB | 7.8 秒、45 MB |
| 装好 python3、pip、git 共占 | 94 MB | 451 MB | 294 MB | 1044 MB | 464 MB |
| pip 装八个常用包 | 都是现成的轮子 | 同 | 同 | 同 | 同 |
| node、npm | 能用 | npm 9.2 要 `foreground-scripts` | 同 Ubuntu | 能用 | 能用 |
| 官方的 rg、gh、deno | deno 跑不了（glibc） | 都能跑 | 都能跑 | 都能跑 | 都能跑 |

压缩格式：Alpine、Ubuntu 是 tar.gz；Debian 的官方 Docker 根文件系统是 tar.gz；Arch 是 tar.zst、Fedora 是 OCI 的 tar.xz：应用现在只解 tar.gz，
这两家要另写解压或者先不放。Arch 在 arm64 上没有官方的小包（Arch Linux ARM 最小 829 MB、只有 md5），建议这一版不放。

## 八、界面（帮手六十四，2026-12-04）

清单这一版是 **Ubuntu（默认、推荐）、Debian、Alpine**（照这个先后）。Debian 13.8 slim：Debian 自己不发最小根文件系统，用 Docker 官方镜像
`debian:trixie-slim` 的层（debuerreotype/docker-debian-artifacts，地址固定提交号），校验值是 OCI 清单里的层摘要，arm64 下载核对过。
Arch（arm64 没有官方小包）和 Fedora（OCI tar.xz）这一版不放，等项目主人定。表里每一项多两个实测的数：`installedBytes`（装好占多大）、
`toolsBytes`（再装 Python 和 git 多占多少）；说明里不写大小，界面照数写，免得两处对不上。

- **首次引导**「是否安装 Linux 环境」在「文件」之后、「完成」之前（`OnbStep.LINUX`）；已经装了、正在装的算做过，不算进总数；这台设备一个能装的都没有时没有这一步。
  清单每项：名字和版本、「推荐」、一句说明、「下载 33 MB · 装好约 120 MB」（1024 进位，和附件区同一种写法）、上次没装完的写下了多少；
  下面「同时装好 Python 和 git」（默认勾上，写多占多少）和「手机还剩 X」。空间不够时红字写还差多少、要多少、还剩多少，「安装」点不了。
  点了安装，这一步换成进度卡片（走到哪、进度条、下了多少、「取消安装」），下面的按钮换成「在后台继续」；结束了写结果。
- **设置 › Linux 环境**：在装的卡片；「已安装」（单选正在用的；「正在用 · 占多大 · 有没有 Python 和 git」；「删除」；没有 Python、git 的有「装 Python 和 git」）；
  「安装别的发行版」（同引导的清单，下面「安装」或者「继续安装」，上次没装完的另有「删除已下载的」）；「在 Linux 环境里运行命令」的开关。
- **装的过程**：`LinuxJobs`，一次做一件、后来的排着（同一个再点不另起）；进度最多每 250 毫秒交一次、换了一段马上交。进度条只在数变了时重画，
  没有一直在走的动画；不知道百分比的一段（更新软件列表）只写「已用 12s」，每秒换一次字。
  Python 和 git：apt 是 `dpkg --configure -a`（上次被打断时先收拾）、`apt-get update`、`apt-get install --no-install-recommends python3
  python3-pip python3-venv git curl ca-certificates`（失败时再 `dpkg --configure -a`）、`apt-get clean`，进度读 `APT::Status-Fd` 的百分比；apk 是 `apk update`、`apk add
  python3 py3-pip git curl ca-certificates`，进度数「(3/25) Installing」。加 curl 和根证书：git、pip 走 https 要根证书，随应用带的 web
  工具（2026-12-15 起由技能换成工具，`<files>/litemiyu/bundled-tools/web`）在系统没有 curl 时进环境里用 curl。
- **失败和取消**（结果卡片写原因，能重试）：没网（下了的接着下）、校验不对（已删，重试从头下）、空间不够、解包出错、取消（下了的留着，
  「继续安装」接着下；解到一半的 `.staging` 马上删）；Python、git 没装上时发行版照样算装好，写原因（连不上软件源、空间不够、包管理器报错、取消了），
  「装 Python 和 git」重试。应用被结束（强行停止、被系统杀）：下次起来时删掉解到一半的 `.staging`，清单里写「上次没装完：已下载 X / Y」。
- **没解决的（实测，模拟器 API 37；帮手六十八补在第十节）**：应用在后台（有前台服务、没被冻住）时，Debian 的 `apt-get install` 配 ca-certificates 那一步
  失败：配置脚本 `update-ca-certificates` 第 138 行 `echo` 写标准输出得到 `I/O error`，两次都这样；回到前台用 `dpkg --configure -a` 配好了。
  同样在后台，Ubuntu 的 apt、Alpine 的 apk 都没出这个错。原因没查清；apt 那一段失败时再跑一次 `dpkg --configure -a`，装没完成
  （dpkg 的状态文件里有 half-configured、unpacked 的包）时设置里照旧给「装 Python 和 git」。
- **在后台**：并进一轮在跑时的那个前台服务（`WorkService`、`TurnGuard`）：在装的算「在忙」，和会话一样拿唤醒锁、起服务，装完、全闲了才停；
  核心不在也留着。通知：只在装时标题「正在安装 Linux 环境」（只装 Python、git 时「正在装 Python 和 git」）、正文「Ubuntu · 正在下载 35%」、
  进度条（不知道百分比的不画）、「取消安装」；会话也在跑时标题照旧，装的那一行写在通知头的小字里。百分比取整，通知最多换一百次。
- **删**：先看有没有在装它（先取消）、里面有没有命令在跑（扫 `/proc` 找这个应用的、`-r` 是这个根的 PRoot 进程和它下面的整棵树，
  `LinuxProcs`）：有就列出是哪几条、给「停止这些命令」（从下往上结束整棵树），停完了再问。问的时候写会删掉多少、不能恢复、删的是正在用的时
  AI 的命令改在哪个里面跑（别的装好的里面照表的先后第一个，没有就是 Android 的 sh）。
- **开关**「在 Linux 环境里运行命令」：存在应用自己的设置里，默认开。核心握手没有 `_meta.litemiyu.linux` 时，这一页上照实写「需要新的核心」。

## 九、给核心的规格（核心那一头另一个帮手做；h58/core-plan.md 的方案甲）

应用起核心时给两个环境变量（路径总是给，文件在不在由这一刻装没装决定），核心每条命令读一次：

- `LITEMIYU_LINUX_SPEC=<files>/linux/spec`：第一行 `on` 或 `off`（开关关着、没有正在用的都是 `off`；文件不在、读不懂的当 `off`），后面一行一项、制表符分隔：
  `id`、`name`（「Ubuntu 26.04.1」，工具说明里写）、`argv`（PRoot 和参数，不带 `-w` 和命令，`ProotCommand.prefix`）、`env`（名字、值；
  `PROOT_LOADER`、`PROOT_TMP_DIR` 和里面的 `PATH`、`HOME`、`LANG`、`TMPDIR`、`TERM=dumb`、这一家另加的；核心 `env_clear` 以后照这些给）、
  `shell`（有 bash 的是 `/bin/bash`，Alpine 是 `/bin/sh`：`--noprofile --norc` 只有 bash 认）。
- `LITEMIYU_LINUX_RUN=<files>/linux/run.sh`：`sh run.sh <命令…>` 在正在用的发行版里、当前目录下跑一条命令（没给命令开 `/bin/sh`）；
  没有正在用的时不存在。开关关着也在：随应用带的 web 工具、linux-setup 技能和 AI 自己都能用它进去。
- 应用在这几时重写两个文件：起来时（应用更新以后 nativeLibraryDir 会变）、装好、换正在用的、删、开关变了。删的是正在用的时，先清掉
  正在用的、写成 `off`，再删根文件系统，删完换成下一个再写：规格不会指着删到一半的根文件系统。
- 核心接上以后在握手里报 `_meta.litemiyu.linux`（版本号），应用照它去掉「需要新的核心」。核心 7a0b029 起报（帮手六十五），
  约定的全文在 docs/01 第十六节；和上面不一样的四处，应用这头照它改了（帮手六十八）：规格多一行可选的 `install<TAB>apt-get install -y`
  （apk 是 `apk add`）；`TERM`、`NO_COLOR`、`PAGER`、`GIT_PAGER`、`GIT_TERMINAL_PROMPT` 由核心给、盖过同名的，规格里不写；
  读不懂、PRoot 不在时核心照旧在 Android 的 sh 里跑、输出最前面说一句原因；在 Linux 环境里的命令拿到 `LITEMIYU_LINUX=<id>`、
  没有 `LITEMIYU_LINUX_RUN`，随应用带的 `web` 工具（`tools/gen-web-tool.sh` 生成的开头那一段）照它判断（在 Linux 里缺 curl 照实说用包管理器装，在 Android 的 sh 里缺 curl、awk 才经 run.sh 进去）。

## 十、失败、卡住、大小（帮手六十八，2026-12-04）

项目主人：「下载失败的话要给重试和跳过的按钮」。引导和设置里会联网、会失败、会等很久的地方逐个过了一遍，表在帮手六十八的笔记里。

- **卡住**：下载 15 秒没有新的字节、装 Python 和 git 60 秒没有新的进度（读出来的样子变了才算：空行、重复的行不算）算卡住（`LinuxTask.stalledFor`）。
  卡片上多一句警告色的说明，按钮换成「跳过」「重试」（引导）或「取消安装」「重试」（设置）。「重试」停下这一次、原地重来（`LinuxJobs.restart`）：
  下载接着下，装包的重跑包管理器，中间不出「已取消」。下载的读超时 30 秒，到了照旧报「连不上」。
- **按钮**（`TaskActions`，JVM 测试守着）：引导里没成的「换一个发行版」「跳过」「重试」（取消了的是「继续安装」、只差 Python 和 git 的是
  「装 Python 和 git」），页底那排这时不画；设置里「关闭」和重来。重来不了的（没有这台手机的包、解不开这种包）只给前面几样。
  下载停在半路的写「已下载的 X / Y 留着，下次接着下」；引导里写跳过以后在「设置 › Linux 环境」里再装；包管理器、解包的原话收在「显示详细信息」里。
- **大小**：「装好约多大」「Python、git 多占多少」「占多少」都是实际占的块（`LinuxFs.diskBytes`：`lstat` 的 `st_blocks`，硬链接只算一次，
  符号链接不跟）。表里的数是 2026-12-04 x86_64 模拟器（Android 13）上量的：

  | | 装好 | Python、git 多占 | 原来（文件大小之和） |
  |---|---|---|---|
  | Ubuntu 26.04.1 | 132,055,040 | 229,646,336 | 90.3 MB、187 MB |
  | Debian 13.8 | 101,052,416 | 209,285,120 | 78.8 MB、170.7 MB |
  | Alpine 3.25.0 | 11,341,824 | 90,308,608 | 11 MB、68 MB |

  空间检查（界面和安装器同一个 `LinuxSpace.need`）多要 128 MB 余量：装 Python、git 时包管理器先下好的包装完才删，Ubuntu 实测最多比装好以后
  多占 41 MB；另给手机自己留一点。
- **后台给 Debian 装包的 I/O error**：包管理器的标准输入改成 `/dev/null`（同核心）。Android 13 模拟器上改前、改后在后台各重装 ca-certificates
  四遍、六遍都成，复现不出来（h64 是在 API 37 上复现的）；`update-ca-certificates` 第 138 行是它第一次写标准输出，写管道不会得到 EIO，
  应用进程没有控制终端（`tty_nr` 0），所以根因不在应用的接法上，没查清；兜底留着。
