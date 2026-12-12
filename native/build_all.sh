#!/usr/bin/env bash
# 把 Android/Bionic 原生的 nginx、php-cgi、mariadbd 注入 jniLibs。
#
# 为什么用 Termux 官方包而不是自己交叉编译：
#   Termux 包就是为 Android Bionic 编译的 PIE 可执行文件，天然满足
#   targetSdk 29+ 的 W^X（必须放进 nativeLibraryDir）要求。
#   自己用 NDK 交叉编译 OpenSSL/PCRE2/MariaDB 需要数小时且极易失败。
#
# 产物：libnginx.so / libphpcgi.so / libmariadbd.so + 递归补齐的 lib*.so
#       由 app/src/main/jniLibs/<abi>/ 装进 APK 的 nativeLibraryDir。
#
# 用法：COMPONENTS=nginx,php,db ./native/build_all.sh
set -u
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
COMPONENTS="${COMPONENTS:-nginx,php,db,frp}"
WORK="$ROOT/native/.work"
OUT="$ROOT/app/src/main/jniLibs"
mkdir -p "$WORK" "$OUT"

# 多镜像回退：任一可达即可
BASES=(
  "https://packages.termux.dev/apt/termux-main"
  "https://mirrors.tuna.tsinghua.edu.cn/termux/termux-main"
  "https://mirror.sjtu.edu.cn/termux/termux-main"
)
BASE=""

declare -A ABI_ARCH=( [arm64-v8a]=aarch64 [armeabi-v7a]=arm [x86_64]=x86_64 )
declare -A MAIN_BIN=( [nginx]="libnginx.so:/usr/bin/nginx"
                      [php]="libphpcgi.so:/usr/bin/php-cgi"
                      [mariadb]="libmariadbd.so:/usr/bin/mariadbd"
                      [frp]="libfrpc.so:/usr/bin/frpc" )
IFS=',' read -ra WANTED <<< "$COMPONENTS"

pick_base() {
  for b in "${BASES[@]}"; do
    if curl -fsSL --retry 2 -m 30 "$b/dists/stable/main/binary-aarch64/Packages.gz" \
        -o "$WORK/Packages.aarch64.gz" 2>/dev/null; then
      BASE="$b"; echo "镜像：$BASE"; gzip -dc "$WORK/Packages.aarch64.gz" > "$WORK/Packages.aarch64"
      return 0
    fi
  done
  echo "! 所有镜像均不可达，跳过原生组件注入（APK 仍会产出，面板显示「未内置」）"
  return 1
}

fetch_index() {
  local arch="$1"
  local out="$WORK/Packages.$arch"
  [ -s "$out" ] && return 0
  curl -fsSL --retry 3 -m 60 "$BASE/dists/stable/main/binary-$arch/Packages.gz" \
       -o "$out.gz" 2>/dev/null || return 1
  gzip -dc "$out.gz" > "$out"
}

# 从 Packages 索引读指定字段
pkg_field() {
  python3 - "$WORK/Packages.$1" "$2" "$3" <<'PY'
import sys
path, want, field = sys.argv[1], sys.argv[2], sys.argv[3]
cur = {}
def emit(c):
    if c.get('Package') == want:
        print(c.get(field, '')); return True
    return False
for line in open(path, encoding='utf-8', errors='replace'):
    if not line.strip():
        if emit(cur): break
        cur = {}
        continue
    if ': ' in line:
        k, v = line.rstrip('\n').split(': ', 1)
        cur[k] = v
else:
    emit(cur)
PY
}

# 下载一个包（含重试），返回 deb 路径
resolve() {
  local arch="$1"
  local pkg="$2"
  local out="$WORK/$arch/$pkg.deb"
  mkdir -p "$WORK/$arch"
  [ -s "$out" ] && return 0
  local f; f="$(pkg_field "$arch" "$pkg" Filename)"
  [ -z "$f" ] && return 1
  curl -fsSL --retry 3 -m 120 "$BASE/$f" -o "$out" 2>/dev/null || return 1
  return 0
}

# 按 Depends 递归展开依赖，输出包名列表（去重、限深）
expand_deps() {
  python3 - "$WORK/Packages.$1" "${WANTED_PKGS[*]}" <<'PY'
import sys, re
path = sys.argv[1]; seeds = sys.argv[2].split()
pkgs = {}
for line in open(path, encoding='utf-8', errors='replace'):
    if not line.strip(): continue
    if ': ' in line:
        k, v = line.rstrip('\n').split(': ', 1)
        if k == 'Package': cur = v; pkgs.setdefault(cur, {})
        else: pkgs[cur][k] = v
seen, queue, out = set(), list(seeds), []
while queue and len(out) < 120:
    p = queue.pop(0)
    if p in seen: continue
    seen.add(p); out.append(p)
    dep = pkgs.get(p, {}).get('Depends', '')
    for part in dep.split(','):
        alt = part.strip().split('|')[0].strip()
        name = re.split(r'[\s(]', alt)[0].strip()
        if name and re.match(r'^[a-zA-Z0-9_.+-]+$', name) and name not in seen:
            queue.append(name)
print(' '.join(out))
PY
}

pick_base || exit 0

for abi in "${!ABI_ARCH[@]}"; do
  arch="${ABI_ARCH[$abi]}"
  echo "== $abi ($arch) =="
  fetch_index "$arch" || { echo "  ! 索引失败，跳过该架构"; continue; }
  sysroot="$WORK/$arch/root"
  mkdir -p "$sysroot" "$OUT/$abi"

  WANTED_PKGS=()
  for w in "${WANTED[@]}"; do
    case "$w" in
      nginx) WANTED_PKGS+=(nginx) ;;
      php)   WANTED_PKGS+=(php) ;;
      db)    WANTED_PKGS+=(mariadb) ;;
      frp)   WANTED_PKGS+=(frp) ;;
    esac
  done
  [ "${#WANTED_PKGS[@]}" = 0 ] && continue

  PKGS="$(expand_deps "$arch")"
  echo "  依赖闭包 $(echo "$PKGS" | wc -w) 个包"
  ok=0
  for p in $PKGS; do
    if resolve "$arch" "$p"; then
      dpkg-deb -x "$WORK/$arch/$p.deb" "$sysroot" 2>/dev/null
      ok=$((ok+1))
    else
      echo "  - 跳过无包 $p"
    fi
  done
  echo "  解包 $ok 个"

  # 依赖 so：必须保留 libssl.so.3 这类带版本后缀的文件名，
  # 否则 Termux 二进制启动时 DT_NEEDED 找不到库，表现为「启动后立刻退出」。
  # APK 的 lib/<abi>/ 下文件名不限 .so，原样复制即可。
  find "$sysroot" -type f \( -name 'lib*.so' -o -name 'lib*.so.*' \) -print 2>/dev/null | while read -r f; do
    cp -f "$f" "$OUT/$abi/$(basename "$f")"
  done

  for pkg in "${!MAIN_BIN[@]}"; do
    val="${MAIN_BIN[$pkg]}"
    soname="${val%%:*}"; rel="${val#*:}"
    # Termux deb 内实际布局是 data/data/com.termux/files/usr/...
    name="${rel##*/}"
    src="$(find "$sysroot" -type f -name "$name" -path '*/usr/bin/*' 2>/dev/null | head -1)"
    if [ -n "$src" ] && [ -f "$src" ]; then
      cp -f "$src" "$OUT/$abi/$soname"
      chmod 755 "$OUT/$abi/$soname"
      echo "  ★ 注入 $soname ($(du -h "$src" | cut -f1))"
    else
      echo "  ! $pkg 主程序未找到，面板将显示「未内置」"
    fi
  done
  echo "  jniLibs/$abi: $(find "$OUT/$abi" -type f 2>/dev/null | wc -l) 个文件"
done

echo "完成。产物在 app/src/main/jniLibs/"
