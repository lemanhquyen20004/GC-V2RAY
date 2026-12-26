#!/bin/sh
# GC V2Ray for Linux servers.
# Usage: install.sh [install|update|reset-password|status|uninstall|help] [options], see usage() below.
# The panel uses plain HTTP unless --tls (self-signed certificate) is given.
# MV_TARBALL=/path/to.tar.gz installs a local build instead of downloading.
set -eu
umask 077
REPO=lemanhquyen20004/GC-V2RAY
DIR=/usr/local/gcv2ray
DATA=/etc/gcv2ray
UNIT=/etc/systemd/system/gcv2ray.service

die() { echo "Error: $*" >&2; exit 1; }
rand() { head -c 256 /dev/urandom | tr -dc 'A-Za-z0-9' | head -c "$1"; }

usage() {
    cat <<EOF
Usage: sudo $me <command> [options]

Commands:
  install          install the service (set up again: new "admin" password)
  update           update the program, keeping settings and password
  reset-password   set a custom user name and password
  status           service status and panel addresses
  uninstall        remove the program (data stays in $DATA)
  help             show this help

Options:
  --alpha          install, update: use the alpha build
  --local          install: panel reachable from this machine only
  --tls            install: HTTPS with a self-signed certificate
  --port N         install: panel port (default: random)
EOF
}

# as "mv2", no command means help; as install.sh it still means install
me=${0##*/}
cmd=install; [ "$me" != mv2 ] || cmd=help
alpha=; listen=0.0.0.0; port=; tls=
while [ $# -gt 0 ]; do
    case $1 in
        install|update|reset-password|status|uninstall) cmd=$1 ;;
        help|-h|--help) usage; exit 0 ;;
        --alpha) alpha=1 ;;
        --local) listen=127.0.0.1 ;;
        --tls) tls=1 ;;
        --port) port=${2:?--port needs a number}; shift ;;
        *) die "unknown argument: $1 (see: $me help)" ;;
    esac
    shift
done
case $port in
    '') ;;
    *[!0-9]*|0*) die "invalid port" ;;
    *) [ "$port" -le 65535 ] || die "invalid port" ;;
esac
[ $cmd != help ] || { usage; exit 0; }
[ "$(id -u)" = 0 ] || die "please run as root"
command -v systemctl >/dev/null || die "systemd is required"

# every address the panel answers on, read back from the service file
show_urls() {
    args=$(sed -n 's/^ExecStart=//p' "$UNIT")
    p=$(echo "$args" | sed -n 's/.*-port \([0-9]*\).*/\1/p')
    scheme=http; case $args in *" -cert "*) scheme=https ;; esac
    echo "  Panel addresses:"
    echo "    $scheme://127.0.0.1:$p  (this machine)"
    case $args in *"-listen 127.0.0.1 "*)
        echo "    remote: ssh -L $p:127.0.0.1:$p root@SERVER"
        return ;;
    esac
    addrs=$(ip -o addr show scope global | awk -v s="$scheme" -v p="$p" '
        $2 != "lo" && $2 != "xraytun0" && !/ deprecated / {
            split($4, a, "/"); h = a[1]; if ($3 == "inet6") h = "[" h "]"
            printf "    %s://%s:%s  (%s)\n", s, h, p, $2
        }')
    [ -z "$addrs" ] || echo "$addrs"
}

save_password() { # user password
    printf '%s\n' "$2" | "$DIR/gcv2ray-pc" -data "$DATA" -set-password "$1"
}

set_password() {
    pass=$(rand 20)
    save_password admin "$pass"
    echo "  User:     admin"
    echo "  Password: $pass   (shown only once)"
}

# read one line without showing it
read_secret() { # prompt
    printf '%s' "$1" >&2
    [ ! -t 0 ] || stty -echo
    IFS= read -r secret || secret=
    [ ! -t 0 ] || { stty echo; echo >&2; }
}

# asks for both; an empty answer keeps the user name / generates a password
ask_password() {
    old=$(sed -n 's/.*"User":"\([A-Za-z0-9._@-]*\)".*/\1/p' "$DATA/auth.json" 2>/dev/null || true)
    old=${old:-admin}
    while :; do
        printf 'User name [%s]: ' "$old" >&2
        read -r name || die "no input, nothing changed"
        name=${name:-$old}
        case $name in
            *[!A-Za-z0-9._@-]*) echo "Use only letters, digits and . _ @ -" >&2 ;;
            *) break ;;
        esac
    done
    trap 'stty echo 2>/dev/null; exit 130' INT TERM
    while :; do
        read_secret "Password (at least 8 characters, empty = random): "
        pass=$secret
        [ -n "$pass" ] || break
        if [ ${#pass} -lt 8 ]; then
            echo "Too short." >&2
        else
            read_secret "Repeat password: "
            [ "$secret" != "$pass" ] || break
            echo "Passwords do not match." >&2
        fi
        [ -t 0 ] || die "nothing changed"
    done
    trap - INT TERM
    random=
    [ -n "$pass" ] || { pass=$(rand 20); random=1; }
    save_password "$name" "$pass"
    echo "  User:     $name"
    [ -z "$random" ] || echo "  Password: $pass   (shown only once)"
}

fetch() {
    case $(uname -m) in
        x86_64) arch=amd64 ;;
        aarch64|arm64) arch=arm64 ;;
        *) die "unsupported CPU: $(uname -m)" ;;
    esac
    tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
    f=GC-V2Ray-linux-$arch.tar.gz
    if [ -n "${MV_TARBALL:-}" ]; then
        cp "$MV_TARBALL" "$tmp/$f"
    else
        base=https://github.com/$REPO/releases/latest/download
        [ -z "$alpha" ] || base=https://raw.githubusercontent.com/$REPO/refs/heads/alpha-build
        curl -fL -o "$tmp/$f" "$base/$f"
        curl -fsSL -o "$tmp/$f.sha256" "$base/$f.sha256"
        (cd "$tmp" && sha256sum -c "$f.sha256") || die "checksum mismatch"
    fi
    tar -C "$tmp" -xzf "$tmp/$f"
    for exe in gcv2ray-pc xray install.sh; do
        [ -f "$tmp/gcv2ray/$exe" ] || die "incomplete archive"
        chmod 755 "$tmp/gcv2ray/$exe"
    done
    systemctl stop gcv2ray 2>/dev/null || true
    rm -rf "$DIR"
    mv "$tmp/gcv2ray" "$DIR"
}

case $cmd in
status)
    systemctl status gcv2ray --no-pager || true
    show_urls ;;
reset-password)
    [ -f "$UNIT" ] || die "not installed"
    ask_password
    systemctl restart gcv2ray
    echo "Password changed." ;;
uninstall)
    systemctl disable --now gcv2ray 2>/dev/null || true
    if [ "$(readlink /usr/local/bin/mv2 || true)" = "$DIR/install.sh" ]; then rm /usr/local/bin/mv2; fi
    rm -rf "$UNIT" "$DIR"
    systemctl daemon-reload
    echo "Removed. Your data is still in $DATA." ;;
update)
    [ -f "$UNIT" ] || die "not installed"
    fetch
    systemctl start gcv2ray
    echo "Updated." ;;
install)
    if [ -e /usr/local/bin/mv2 ] || [ -L /usr/local/bin/mv2 ]; then
        [ "$(readlink /usr/local/bin/mv2 || true)" = "$DIR/install.sh" ] || die "/usr/local/bin/mv2 is already in use"
    fi
    [ -c /dev/net/tun ] || die "/dev/net/tun is missing (enable TUN for this VPS/container)"
    for c in ip curl tar ${tls:+openssl}; do command -v $c >/dev/null || die "please install: $c"; done
    [ -n "$port" ] || port=$(( $(od -An -N2 -tu2 /dev/urandom) % 40000 + 20000 ))
    fetch
    mkdir -p "$DATA"; chmod 700 "$DATA"
    scheme=http; tlsargs=
    if [ -n "$tls" ]; then scheme=https; tlsargs="-cert $DATA/cert.pem -key $DATA/key.pem"; fi
    if [ -n "$tls" ] && { [ ! -f "$DATA/cert.pem" ] || [ ! -f "$DATA/key.pem" ]; }; then
        openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -nodes -days 825 \
            -subj /CN=gcv2ray -keyout "$DATA/key.pem" -out "$DATA/cert.pem" 2>/dev/null
    fi
    cat > "$UNIT" <<UNIT_EOF
[Unit]
Description=GC V2Ray panel
Wants=network-online.target
After=network-online.target

[Service]
ExecStart=$DIR/gcv2ray-pc -data $DATA -listen $listen -port $port $tlsargs
Restart=on-failure
RestartSec=3
UMask=0077

[Install]
WantedBy=multi-user.target
UNIT_EOF
    mkdir -p /usr/local/bin
    ln -sf "$DIR/install.sh" /usr/local/bin/mv2
    echo "GC V2Ray installed."
    set_password
    systemctl daemon-reload
    systemctl enable gcv2ray >/dev/null 2>&1
    systemctl restart gcv2ray
    show_urls
    if [ -n "$tls" ]; then
        echo "  The certificate is self-signed, so the browser will warn once. Fingerprint:"
        openssl x509 -in "$DATA/cert.pem" -noout -fingerprint -sha256
    elif [ $listen = 0.0.0.0 ]; then
        echo "  Warning: plain HTTP, the password is sent unencrypted. Use --tls, --local or a VPN."
    fi
    echo "  Manage with: mv2 help" ;;
esac
