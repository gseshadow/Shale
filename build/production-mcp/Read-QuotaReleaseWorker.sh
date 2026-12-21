#!/usr/bin/env bash
# The runner substitutes the reviewed file and a fresh challenge before the operator runs this.
set -euo pipefail
jar=/home/site/wwwroot/__FILE__
matches=0
[[ -f $jar && ! -L $jar ]]
for proc in /proc/[0-9]*; do
    exe=$(readlink "$proc/exe" 2>/dev/null) || continue
    [[ $exe == */java ]] || continue
    mapfile -d '' -t argv < "$proc/cmdline" 2>/dev/null || continue
    for ((i=0; i+1<${#argv[@]}; i++)); do
        [[ ${argv[i]} == -jar ]] || continue
        running=${argv[i+1]}
        if [[ $running != /* ]]; then running="$(readlink "$proc/cwd")/$running"; fi
        [[ $(realpath -e -- "$running") == "$jar" ]] || exit 1
        found=0
        for fd in "$proc"/fd/*; do
            [[ $(readlink "$fd" 2>/dev/null) == "$jar" && "$fd" -ef "$jar" ]] || continue
            before=$(awk '{print $22}' "$proc/stat")
            hash=$(sha256sum < "$fd")
            after=$(awk '{print $22}' "$proc/stat")
            [[ "$before" =~ ^[0-9]+$ && "$before" == "$after" && "$fd" -ef "$jar" ]] || exit 1
            process="${proc##*/}:$before"
            ((matches+=1))
            found=1
            break
        done
        [[ $found -eq 1 ]] || exit 1
        break
    done
done
[[ $matches -eq 1 && $WEBSITE_INSTANCE_ID =~ ^[A-Za-z0-9_-]{3,128}$ ]]
printf 'SHALE_WORKER __NONCE__ %s %s %s\n' "$WEBSITE_INSTANCE_ID" "$process" "${hash%% *}"
