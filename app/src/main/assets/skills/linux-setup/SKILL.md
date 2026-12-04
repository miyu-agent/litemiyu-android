---
name: linux-setup
description: "Install Python, pip, git, compilers, Node and other Linux tools in this phone's Linux environment, or tell the user how to get one when it is missing. Use when a command needs python3, pip, git, gcc, node or another program Android lacks (command not found; 装 Python、装 git、装编译器)."
metadata:
  display_name: Install Linux tools
  display_name_zh: 装 Linux 工具
  summary: Install Python, git and other tools in the Linux environment
  summary_zh: 在 Linux 环境里装 Python、git 这些工具
---

# Install Linux tools

Android's own shell has no python3, pip, git, gcc or node. LiteMiyu can install a Linux distribution (Ubuntu, Debian or Alpine) in its own storage and run commands in it; the user installs it in Settings › Linux environment, or in the first-run setup.

## 1. Find out where commands run

```sh
cat /etc/os-release 2>/dev/null | grep -E '^(ID|VERSION_ID)=' || echo "android"; echo "linux=${LITEMIYU_LINUX:-} run=${LITEMIYU_LINUX_RUN:-}"
```

- `ID=ubuntu`, `ID=debian` or `ID=alpine` (and `linux=` is followed by that id): your commands already run in the Linux environment. Go on with step 2 and run the commands as they are.
- `android`, and `run=` is followed by a path to a file that exists (`[ -f "$LITEMIYU_LINUX_RUN" ]`): a Linux environment is installed, but your commands run in Android's shell. Put `sh "$LITEMIYU_LINUX_RUN"` in front of each command to run it inside, in the same working folder, for example `sh "$LITEMIYU_LINUX_RUN" apt-get update`. For a pipeline or `&&`, wrap it: `sh "$LITEMIYU_LINUX_RUN" sh -c 'cd src && make'`. Run `sh "$LITEMIYU_LINUX_RUN" cat /etc/os-release` to see which distribution it is.
- `android` and no such file: there is no Linux environment. Do not try to install anything. Tell the user that Python, git and similar tools need the Linux environment, which they can install in Settings › Linux environment (Ubuntu is a download of a few tens of MB; with Python and git it takes a few hundred MB). Then stop.

## 2. Install with the distribution's package manager

You are root inside the environment; do not use sudo. Check first whether the program is already there (`command -v python3 git`): when the user installed the environment they could tick "Also install Python and git".

| ID | Update the package list (first time) | Install |
|---|---|---|
| ubuntu, debian | `apt-get update` | `apt-get install -y --no-install-recommends python3 python3-pip python3-venv git` |
| alpine | `apk update` | `apk add python3 py3-pip git` |

- Compilers: `build-essential` (ubuntu, debian), `build-base` (alpine). Node: `nodejs npm`.
- `--no-install-recommends` keeps apt from pulling in hundreds of MB of extras the user did not ask for; leave it out only when a package needs its recommends.
- Check after installing: `python3 --version && git --version`.
- If apt says dpkg was interrupted, run `dpkg --configure -a` and install again.

## 3. Python packages

The distribution owns the system Python, so `pip install` outside a virtual environment is refused (`externally-managed-environment`). Make one per project:

```sh
python3 -m venv .venv && . .venv/bin/activate && pip install requests
```

- Prefer the distribution's package when there is one (`apt-get install python3-numpy`, `apk add py3-numpy`): nothing to compile.
- Common packages (numpy, pandas, pydantic, cryptography, lxml, pillow) have ready wheels for Linux on arm64. If a `pip install` starts compiling for minutes, tell the user and suggest the distribution's package.

## Notes

- Downloads come from the distribution's servers. Before a large install, tell the user the size apt or apk reports; the phone's storage is limited.
- Programs run more slowly than on a computer: every system call goes through PRoot. A `git status` in a large repository or an install that compiles can take minutes.
- The phone's shared storage (`/storage/emulated/0/...`) and the working folder have the same paths inside and outside, so files you write inside are on the phone.
- npm from Ubuntu and Debian is set up with `foreground-scripts=true`; without it, package install scripts crash under PRoot.
- Prebuilt programs downloaded from the web must match the CPU (`uname -m`, `aarch64` on most phones) and, on Alpine, be musl builds; glibc builds such as deno do not run there.
- Android's own commands (`am`, `pm`, `getprop`) are not inside the environment.
