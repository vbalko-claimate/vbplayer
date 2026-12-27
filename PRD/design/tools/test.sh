#!/usr/bin/env bash
# Kontraktní testy + oddělení zdroje + kontrola prototypu v Chromu bez okna (scénáře a náhodné mačkání běží souběžně).
cd "$(dirname "$0")/.." || exit 1
CHROME=${CHROME:-"/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"}; T=$(mktemp -d)
fail=0; node --test contract/contract-tests.mjs contract/separation-tests.mjs > "$T/k" 2>&1 || fail=1; grep -E "^(✖|ℹ (pass|fail))" "$T/k"
run() { "$CHROME" --headless=new --disable-gpu --no-first-run --user-data-dir="$T/$1" --allow-file-access-from-files --window-size=1320,900 --virtual-time-budget=400000 --dump-dom "file://$PWD/tools/test.html?p=$2&n=$3&s=$4" 2>/dev/null > "$T/$1.html" &
  local pid=$!; ( sleep 55; kill $pid 2>/dev/null ) & local w=$!; wait $pid; kill $w 2>/dev/null
  echo "== $1"; node -e 'const m=require("fs").readFileSync(process.argv[1],"utf8").match(/<pre id="res">([\s\S]*?)<\/pre>/);console.log(m?m[1].replace(/&gt;/g,">").replace(/&lt;/g,"<").replace(/&amp;/g,"&"):"bez výstupu")' "$T/$1.html"; }
run scenare scenare 0 1 > "$T/a" & run chuze-1 chuze 1200 7 > "$T/b" & run chuze-2 chuze 1200 99 > "$T/c" & wait
cat "$T/a" "$T/b" "$T/c"
# Neúspěch musí být poznat i podle návratového kódu, jinak by CI prošlo vždycky.
grep -qE "^(CHYBA|bez výstupu)" "$T/a" "$T/b" "$T/c" && fail=1
[ "$(cat "$T/a" "$T/b" "$T/c" | grep -c "^žádná chyba JS")" = 3 ] || fail=1
rm -rf "$T"; exit $fail
