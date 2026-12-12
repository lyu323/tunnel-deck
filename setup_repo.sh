#!/usr/bin/env bash
# 一键：创建 GitHub 仓库 -> 推送源码 -> 触发 Actions 出 APK -> 下载 APK
# 用法：GH_TOKEN=ghp_xxx ./setup_repo.sh [仓库名] [用户名]
set -euo pipefail
REPO="${1:-tunnel-deck}"
OWNER="${2:-lyu323}"
HERE="$(cd "$(dirname "$0")" && pwd)"
cd "$HERE"

if [ -z "${GH_TOKEN:-}" ]; then
  echo "需要 GitHub Personal Access Token（勾选 repo 权限）："
  echo "  export GH_TOKEN=ghp_xxxxxxxxxxxx"
  echo "  ./setup_repo.sh"
  exit 1
fi

api() { curl -fsSL -H "Authorization: Bearer $GH_TOKEN" \
             -H "Accept: application/vnd.github+json" \
             -H "X-GitHub-Api-Version: 2022-11-28" "$@"; }

if [ -z "$OWNER" ]; then
  OWNER="$(api https://api.github.com/user | python3 -c 'import sys,json;print(json.load(sys.stdin)["login"])')"
fi
echo "账号：$OWNER  仓库：$REPO"

# 已存在则不重复创建
code="$(curl -s -o /dev/null -w '%{http_code}' \
        -H "Authorization: Bearer $GH_TOKEN" \
        https://api.github.com/repos/"$OWNER"/"$REPO")"
if [ "$code" = "200" ]; then
  echo "仓库已存在，直接推送"
else
  api -X POST https://api.github.com/user/repos \
      -d "{\"name\":\"$REPO\",\"description\":\"无 root 的安卓内网穿透运维面板（Nginx/PHP/MariaDB + frpc）\",\"private\":false,\"has_issues\":true}" \
      > /dev/null
  echo "已创建公开仓库"
fi

git init -q 2>/dev/null || true
git add -A
git -c user.name="TunnelDeck" -c user.email="tunneldeck@local" \
    commit -qm "TunnelDeck 1.0.0: 无 root 隧道运维面板" 2>/dev/null || true
git branch -M main
git remote remove origin 2>/dev/null || true
git remote add origin "https://${OWNER}:${GH_TOKEN}@github.com/${OWNER}/${REPO}.git"
git push -u origin main --force
# 推送完立刻把 token 从 remote 里抹掉
git remote set-url origin "https://github.com/${OWNER}/${REPO}.git"

echo
echo "源码：https://github.com/${OWNER}/${REPO}"
echo "构建：https://github.com/${OWNER}/${REPO}/actions"
echo
echo "等待 Actions 完成后用下面命令取 APK："
echo "  gh run list --repo ${OWNER}/${REPO} --limit 1"
echo "  gh run download --repo ${OWNER}/${REPO} -n TunnelDeck-release"
echo
echo "或打 tag 自动发 Release："
echo "  git tag v1.0.0 && git push origin v1.0.0"
