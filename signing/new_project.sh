#!/usr/bin/env bash
# 新项目开工第一步：把「固定签名」基建复制过去，杜绝同包名不同证书导致的安装冲突。
#
# 用法：./signing/new_project.sh /path/to/new-repo
# 之后把打印出来的 CI 片段粘进新仓库 workflow 的编译步骤之前。
set -eu
SRC="$(cd "$(dirname "$0")" && pwd)"
DEST="${1:-}"
if [ -z "$DEST" ]; then echo "用法: $0 <新仓库目录>"; exit 1; fi
mkdir -p "$DEST/signing" "$DEST/.github/workflows"
cp "$SRC/tunneldeck.jks.base64" "$DEST/signing/app.jks.base64"
cat > "$DEST/.github/workflows/_signing-snippet.yml" <<'EOF'
# 粘贴到编译步骤之前；绝不要在 CI 里用 keytool 随机生成 keystore
- name: 固定签名证书（跨版本同证书）
  env:
    SIGNING_KEYSTORE_B64: ${{ secrets.SIGNING_KEYSTORE_B64 }}
  run: |
    if [ -n "$SIGNING_KEYSTORE_B64" ]; then
      echo "$SIGNING_KEYSTORE_B64" | base64 -d > debug.keystore
    else
      base64 -d signing/app.jks.base64 > debug.keystore
    fi
    keytool -list -v -keystore debug.keystore -storepass android \
      -alias androiddebugkey 2>/dev/null | grep -E 'SHA1:|SHA256:' | head -2
EOF
cat > "$DEST/signing/README.md" <<'EOF'
# 新项目签名检查清单（每次开新仓库都过一遍）

1. **证书固定**：CI 只解码仓库内 `app.jks.base64` 或 Actions Secret，绝不现场 `keytool -genkeypair`。
   同包名 + 不同证书 = 用户覆盖安装必报「软件包与现有软件包存在冲突 / 开发者签名有异常」。
2. **包名唯一**：`applicationId` 不与已有项目重复；不同项目本来就应分开。
3. **图标齐全**：`mipmap-*` 的 `ic_launcher.png` + `mipmap-anydpi-v26` 自适应图标；
   Manifest 必须写 `android:icon`，不要用 `@android:drawable/...` 系统图标顶替。
4. **版本号递增**：`versionCode` 每次 +1，`versionName` 同步。
5. **发布前核验**：解包 APK 比对签名证书 SHA-256 与 `app.jks.base64` 的指纹一致。

> 这份证书是演示证书，用于保证覆盖安装一致性；正式分发请换成自己的证书并放入 Actions Secrets。
EOF
echo "已写入：$DEST/signing/app.jks.base64"
echo "已写入：$DEST/.github/workflows/_signing-snippet.yml"
echo "已写入：$DEST/signing/README.md"
echo
TMP="$DEST/.fingerprint.jks"
base64 -d "$SRC/tunneldeck.jks.base64" > "$TMP"
echo "证书 SHA-256：$(keytool -list -v -keystore "$TMP" -storepass android -alias androiddebugkey 2>/dev/null | grep 'SHA256:' | head -1 | sed 's/^ *//')"
rm -f "$TMP"