#!/usr/bin/env bash
# =============================================================================
# Thingory / 物志 —— Android 唯一 Release 签名密钥初始化与 GitHub Secrets 上传脚本
#
# 功能：
#   1. 在仓库外部安全路径（默认 ~/.thingory/thingory-release.jks）生成唯一正式签名密钥
#      （若文件已存在则提示复用，绝不静默覆盖毁掉唯一签名密钥）。
#   2. 通过静默交互（read -rs）读取密码，仅驻留脚本内存，不回显、不落盘、不进入进程参数。
#   3. 打印密钥路径与 SHA-256 证书指纹。
#   4. 可选调用 gh CLI 一键上传 4 个 GitHub Actions Secrets：
#      - ANDROID_KEYSTORE_BASE64
#      - ANDROID_KEYSTORE_PASSWORD
#      - ANDROID_KEY_ALIAS
#      - ANDROID_KEY_PASSWORD
#
# 用法：
#   ./scripts/setup-android-signing.sh [自定义 keystore 路径]
# =============================================================================

set -euo pipefail

KEYSTORE_PATH="${1:-${KEYSTORE_PATH:-${HOME}/.thingory/thingory-release.jks}}"
KEY_ALIAS="${KEY_ALIAS:-thingory}"
DNAME="${DNAME:-CN=Thingory, OU=Android, O=Thingory, EMAILADDRESS=dingyi222666@foxmail.com}"

STORE_PASS=""
STORE_PASS_CONFIRM=""
KEYTOOL_PASS=""

cleanup() {
  unset STORE_PASS STORE_PASS_CONFIRM KEYTOOL_PASS || true
}
trap cleanup EXIT

info() {
  printf '\033[1;34m[INFO]\033[0m %s\n' "$*"
}

success() {
  printf '\033[1;32m[OK]\033[0m %s\n' "$*"
}

warn() {
  printf '\033[1;33m[WARN]\033[0m %s\n' "$*"
}

error() {
  printf '\033[1;31m[ERROR]\033[0m %s\n' "$*" >&2
}

# 查找真正可用的 keytool（兼容 macOS Homebrew JDK / /usr/libexec/java_home / Android Studio JBR / Linux）
find_keytool() {
  local candidates=()

  if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME}/bin/keytool" ]]; then
    candidates+=("${JAVA_HOME}/bin/keytool")
  fi

  if [[ "$(uname -s)" == "Darwin" ]]; then
    if [[ -x "/usr/libexec/java_home" ]]; then
      local jh
      for ver in 21 17 ""; do
        if [[ -n "${ver}" ]]; then
          jh="$(/usr/libexec/java_home -v "${ver}" 2>/dev/null || true)"
        else
          jh="$(/usr/libexec/java_home 2>/dev/null || true)"
        fi
        if [[ -n "${jh}" && -x "${jh}/bin/keytool" ]]; then
          candidates+=("${jh}/bin/keytool")
        fi
      done
    fi

    local brew_kt
    for brew_kt in \
      /opt/homebrew/opt/openjdk@21/bin/keytool \
      /opt/homebrew/opt/openjdk@17/bin/keytool \
      /opt/homebrew/opt/openjdk/bin/keytool \
      /usr/local/opt/openjdk@21/bin/keytool \
      /usr/local/opt/openjdk@17/bin/keytool \
      /usr/local/opt/openjdk/bin/keytool \
      "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/keytool"; do
      if [[ -x "${brew_kt}" ]]; then
        candidates+=("${brew_kt}")
      fi
    done
  fi

  if command -v keytool >/dev/null 2>&1; then
    candidates+=("$(command -v keytool)")
  fi

  local kt
  for kt in ${candidates[@]+"${candidates[@]}"}; do
    if "${kt}" -help >/dev/null 2>&1; then
      printf '%s\n' "${kt}"
      return 0
    fi
  done

  return 1
}

KEYTOOL_BIN="$(find_keytool || true)"
if [[ -z "${KEYTOOL_BIN}" ]]; then
  error "未找到可用的 JDK keytool。"
  echo "请先安装 JDK 21（macOS 示例：brew install openjdk@21）或设置 JAVA_HOME 后重试。" >&2
  exit 1
fi

echo "=================================================================="
echo "  Thingory Android 唯一 Release 签名密钥配置向导"
echo "=================================================================="
info "使用 keytool: ${KEYTOOL_BIN}"
info "密钥路径:     ${KEYSTORE_PATH}"
info "密钥别名:     ${KEY_ALIAS}"
info "证书主体:     ${DNAME}"
echo ""

# 防止用户误把路径指定在 git 仓库内部
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
KEYSTORE_DIR="$(dirname "${KEYSTORE_PATH}")"
mkdir -p "${KEYSTORE_DIR}"
chmod 700 "${KEYSTORE_DIR}"
ABS_KEYSTORE_DIR="$(cd "${KEYSTORE_DIR}" && pwd)"
KEYSTORE_PATH="${ABS_KEYSTORE_DIR}/$(basename "${KEYSTORE_PATH}")"

if [[ "${KEYSTORE_PATH}" == "${REPO_ROOT}"/* ]]; then
  warn "检测到目标路径位于 Git 仓库目录内（${KEYSTORE_PATH}）！"
  warn "虽然 .gitignore 已忽略 *.jks / *.keystore，仍强烈建议将签名密钥放在仓库外部（如 ~/.thingory/）。"
  read -r -p "确认仍要使用此路径吗？[y/N]: " confirm_in_repo
  if [[ ! "${confirm_in_repo}" =~ ^[Yy]$ ]]; then
    info "已取消操作。"
    exit 0
  fi
fi

REUSE_EXISTING=false
if [[ -f "${KEYSTORE_PATH}" ]]; then
  warn "检测到签名密钥已存在：${KEYSTORE_PATH}"
  warn "为保护您的唯一签名（丢弃或覆盖将导致已安装应用无法覆盖升级），脚本绝不会自动覆盖它。"
  read -r -p "是否复用此现有密钥查看指纹并上传至 GitHub Secrets？[Y/n]: " reuse_choice
  reuse_choice="${reuse_choice:-Y}"
  if [[ "${reuse_choice}" =~ ^[Yy]$ ]]; then
    REUSE_EXISTING=true
  else
    info "已安全退出，未改动任何现有密钥文件。"
    echo "如需生成新的独立密钥，请传入新路径：./scripts/setup-android-signing.sh ~/.thingory/other.jks"
    exit 0
  fi
fi

if [[ "${REUSE_EXISTING}" == true ]]; then
  echo ""
  while true; do
    read -r -s -p "请输入现有密钥密码（不回显）: " STORE_PASS
    echo ""
    if [[ -z "${STORE_PASS}" ]]; then
      warn "密码不能为空，请重试。"
      continue
    fi
    if env KEYTOOL_PASS="${STORE_PASS}" "${KEYTOOL_BIN}" -list \
      -keystore "${KEYSTORE_PATH}" \
      -alias "${KEY_ALIAS}" \
      -storepass:env KEYTOOL_PASS >/dev/null 2>&1; then
      success "现有密钥密码校验通过。"
      break
    else
      error "密码错误或别名 '${KEY_ALIAS}' 不存在于该密钥库，请重试（Ctrl+C 退出）。"
    fi
  done
else
  echo ""
  echo "请为新密钥设置密码（至少 6 位，输入过程不会回显）："
  while true; do
    read -r -s -p "输入密码:     " STORE_PASS
    echo ""
    if [[ ${#STORE_PASS} -lt 6 ]]; then
      warn "密码长度必须 >= 6 位，请重新输入。"
      continue
    fi
    read -r -s -p "再次确认密码: " STORE_PASS_CONFIRM
    echo ""
    if [[ "${STORE_PASS}" != "${STORE_PASS_CONFIRM}" ]]; then
      warn "两次输入的密码不一致，请重新输入。"
      continue
    fi
    unset STORE_PASS_CONFIRM
    break
  done

  echo ""
  info "正在生成 2048-bit RSA（PKCS12，有效期 10000 天）唯一签名密钥..."
  env KEYTOOL_PASS="${STORE_PASS}" "${KEYTOOL_BIN}" -genkeypair \
    -keystore "${KEYSTORE_PATH}" \
    -storetype PKCS12 \
    -alias "${KEY_ALIAS}" \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "${DNAME}" \
    -storepass:env KEYTOOL_PASS \
    -keypass:env KEYTOOL_PASS

  chmod 600 "${KEYSTORE_PATH}"
  success "唯一签名密钥已生成并设置权限 600：${KEYSTORE_PATH}"
fi

echo ""
info "证书信息与 SHA-256 指纹："
echo "------------------------------------------------------------------"
echo "密钥文件: ${KEYSTORE_PATH}"
env KEYTOOL_PASS="${STORE_PASS}" "${KEYTOOL_BIN}" -list -v \
  -keystore "${KEYSTORE_PATH}" \
  -alias "${KEY_ALIAS}" \
  -storepass:env KEYTOOL_PASS \
  | grep -E '(Alias name|别名|Creation date|创建日期|Owner|所有者|Valid from|有效期|SHA256|SHA-256)' || true
echo "------------------------------------------------------------------"
echo ""

# 检测 gh CLI 并询问是否上传 GitHub Secrets
if command -v gh >/dev/null 2>&1; then
  if gh auth status >/dev/null 2>&1; then
    DEFAULT_REPO="$(cd "${REPO_ROOT}" && gh repo view --json nameWithOwner -q .nameWithOwner 2>/dev/null || true)"
    echo "检测到 GitHub CLI (gh) 已登录。"
    read -r -p "是否立即将 4 个签名 Secrets 上传到 GitHub Actions？[Y/n]: " upload_choice
    upload_choice="${upload_choice:-Y}"

    if [[ "${upload_choice}" =~ ^[Yy]$ ]]; then
      TARGET_REPO=""
      if [[ -n "${DEFAULT_REPO}" ]]; then
        read -r -p "目标仓库（直接回车默认使用 ${DEFAULT_REPO}）: " input_repo
        TARGET_REPO="${input_repo:-${DEFAULT_REPO}}"
      else
        read -r -p "请输入目标仓库（格式 owner/repo）: " TARGET_REPO
      fi

      if [[ -z "${TARGET_REPO}" ]]; then
        warn "未提供目标仓库，跳过 Secrets 上传。"
      else
        info "正在向 ${TARGET_REPO} 上传 4 个 Android 签名 Secrets..."

        # 跨平台（macOS BSD base64 & GNU base64）无换行 Base64 编码，通过 stdin 传递避免泄露到命令行参数
        base64 < "${KEYSTORE_PATH}" | tr -d '\r\n' | gh secret set ANDROID_KEYSTORE_BASE64 -R "${TARGET_REPO}"
        printf '%s' "${STORE_PASS}" | gh secret set ANDROID_KEYSTORE_PASSWORD -R "${TARGET_REPO}"
        printf '%s' "${KEY_ALIAS}" | gh secret set ANDROID_KEY_ALIAS -R "${TARGET_REPO}"
        printf '%s' "${STORE_PASS}" | gh secret set ANDROID_KEY_PASSWORD -R "${TARGET_REPO}"

        success "全部 4 个 Secrets 已成功写入 ${TARGET_REPO}！"
        echo "  - ANDROID_KEYSTORE_BASE64"
        echo "  - ANDROID_KEYSTORE_PASSWORD"
        echo "  - ANDROID_KEY_ALIAS (${KEY_ALIAS})"
        echo "  - ANDROID_KEY_PASSWORD"
      fi
    else
      info "已跳过自动上传 Secrets。后续可随时重新运行本脚本选择复用现有密钥上传。"
    fi
  else
    warn "检测到 gh CLI，但尚未登录。可先运行 'gh auth login'，然后重新执行本脚本复用现有密钥一键上传 Secrets。"
  fi
else
  warn "未安装 GitHub CLI (gh)，已跳过自动上传 Secrets。"
  echo "安装方式（macOS）：brew install gh && gh auth login"
  echo "安装登录后重新执行本脚本，选择复用现有密钥即可自动上传。"
fi

echo ""
echo "=================================================================="
echo "  ⚠️  重要安全提醒（请务必备份！）"
echo "=================================================================="
echo "  1. 请立即将以下唯一签名文件备份到密码管理器（如 1Password / Bitwarden"
echo "     / Apple 密码）或离线加密盘："
echo "       ${KEYSTORE_PATH}"
echo "  2. 请同步记录刚才设置的密钥密码与别名（alias: ${KEY_ALIAS}）。"
echo "  3. 一旦丢失此密钥或密码，未来发版将无法在已安装设备上直接覆盖升级。"
echo "  4. 切勿将该 .jks 文件提交到 Git 仓库。"
echo "=================================================================="
