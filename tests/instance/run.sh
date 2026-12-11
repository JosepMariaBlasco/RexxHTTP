#!/bin/sh
# run.sh -- RexxHTTP in interpreter instances of an adapter's own, several in
# one process at the same time (as BSF4ooRexx runs it in a servlet container).
#
#   sh tests/instance/run.sh [OOREXX_PREFIX]      (default /usr/local)
#
# Builds instances.cpp, then: 8 instances at once, each sleeping 1 s inside
# its rexxlet (they must overlap: wall time well under 8 s), and 20 rounds of
# 32 instances at once. Every instance must see its own request (method,
# arguments, body, a variable of its own, before and after the others ran)
# and none of the decoys that driver.rex puts in the process environment.
set -u
prefix=${1:-/usr/local}
here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
c++ -O2 -o "$work/instances" "$here/instances.cpp" -I"$prefix/include" \
    -L"$prefix/lib" -lrexx -lrexxapi -lpthread || { echo "FAIL: build"; exit 1; }

bad=0
check() { # round n
  for i in $(seq 0 $(($2 - 1))); do
    f=$work/out/t$i.txt
    if [ $((i % 2)) = 0 ]; then m=GET; a="a=$i"; p="post="
    else m=POST; a="a=body$i"; p="post=a=body$i&b=$i"; fi
    for want in "method=$m" "$a" "$p" "custom=t$i" "after=t$i"; do
      grep -qx -- "$want" "$f" 2>/dev/null || { echo "FAIL: round $1, t$i lacks '$want'"; bad=$((bad + 1)); }
    done
    if grep -q "process" "$f" 2>/dev/null; then echo "FAIL: round $1, t$i read the process environment"; bad=$((bad + 1)); fi
  done
}

rm -rf "$work/out"; mkdir "$work/out"
start=$(date +%s)
"$work/instances" "$here/driver.rex" 8 1 "$work/out" || { echo "FAIL: instances (8, sleep 1)"; bad=$((bad + 1)); }
wall=$(( $(date +%s) - start ))
check overlap 8
if [ "$wall" -ge 4 ]; then echo "FAIL: 8 instances sleeping 1 s took ${wall} s: they did not overlap"; bad=$((bad + 1)); fi
echo "8 instances, 1 s each: ${wall} s"

for r in $(seq 1 20); do
  rm -rf "$work/out"; mkdir "$work/out"
  "$work/instances" "$here/driver.rex" 32 0 "$work/out" || { echo "FAIL: instances (round $r)"; bad=$((bad + 1)); }
  check "$r" 32
done
echo "20 rounds of 32 instances"

if [ "$bad" = 0 ]; then echo "OK: every instance saw its own request"; exit 0; fi
echo "$bad failure(s)"; exit 1
