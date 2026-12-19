# Find the main persistent process by exact name, UID and kernel start time.
expected_uid=$1
mode=$2
set -f

identity() {
    local proc=/proc/$1 name real effective saved fs stat
    [ -r "$proc/cmdline" ] && [ -r "$proc/stat" ] || return 1
    name=$(tr '\000' '\n' < "$proc/cmdline" | head -n 1)
    [ "$name" = com.android.systemui ] || return 1
    read -r real effective saved fs <<EOF
$(sed -n 's/^Uid:[[:space:]]*//p' "$proc/status")
EOF
    [ "$real" = "$expected_uid" ] && [ "$effective" = "$expected_uid" ] &&
        [ "$saved" = "$expected_uid" ] && [ "$fs" = "$expected_uid" ] || return 1
    stat=$(cat "$proc/stat") || return 1
    set -- ${stat##*) }
    [ "$#" -ge 20 ] && [ "$1" != Z ] && [ "$1" != X ] || return 1
    printf '%s\n' "${20}"
}

locate() {
    local pids pid start found=
    pids=$(pidof com.android.systemui)
    case $? in 0|1) ;; *) return 2 ;; esac
    for pid in $pids; do
        case "$pid" in ''|*[!0-9]*) return 2 ;; esac
        [ "$pid" -gt 1 ] || return 2
        start=$(identity "$pid") || continue
        [ -z "$found" ] || return 2
        found="$pid $start"
    done
    [ -n "$found" ] || return 1
    printf '%s\n' "$found"
}

initial=$(locate)
case $? in 0) ;; 1) exit 80 ;; *) exit 81 ;; esac
case "$mode" in
    check) exit 0 ;;
    signal|restart) ;;
    *) exit 2 ;;
esac
set -- $initial
old_pid=$1
old_start=$2
active_user=$(am get-current-user) || exit $?
[ "$active_user" = 0 ] || exit 78
[ "$(identity "$old_pid")" = "$old_start" ] || exit 82
kill -TERM "$old_pid" || exit $?
[ "$mode" = signal ] && exit 0

# Android owns the relaunch. PID alone cannot distinguish reuse of the same PID.
for attempt in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15; do
    sleep 1
    current=$(locate) || continue
    if [ "$current" != "$initial" ]; then
        printf '%s\n' DPIS_SYSTEM_UI_REBUILT
        exit 0
    fi
done
exit 83
