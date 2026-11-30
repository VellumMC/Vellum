# Source this file. Defines jrun: runs a JDK 25 tool directly, or inside the distrobox named by VELLUM_DISTROBOX
# when javac is not on PATH.
# A local, untracked tools/local.env may set VELLUM_DISTROBOX.
ENV_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [ -f "$ENV_DIR/local.env" ]; then
    . "$ENV_DIR/local.env"
fi
if command -v javac >/dev/null 2>&1; then
    jrun() { "$@"; }
else
    jrun() { distrobox enter "${VELLUM_DISTROBOX:?JDK 25 not found: put javac on PATH or set VELLUM_DISTROBOX to a distrobox that has it}" -- "$@"; }
fi
