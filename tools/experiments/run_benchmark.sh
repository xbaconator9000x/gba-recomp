#!/bin/sh
set -eu
# Run from private directory containing xgba.gba, sidecar.json, runtime-sidecar.bin,
# out/xgba.so, assets and the replay input. Pass absolute adapted recomp executable.
R="$1"
for trial in 1 2 3; do
 case $trial in 1) order="0 2 4";; 2) order="4 0 2";; 3) order="2 4 0";; esac
 mkdir -p results
 for scale in $order; do
 RECOMP_XGBA_MANIFEST=$PWD/sidecar.json RECOMP_BENCH_FROM=2700 RECOMP_HD_SCALE=$scale RECOMP_HD_ASSETS=$PWD/assets RECOMP_HD_OUT=$PWD/results/hd-$scale-$trial.ppm python time_run.py "$R" runc xgba.gba --frames 3350 --input walk-newbark.input --out results/native-$scale-$trial.ppm >results/run-$scale-$trial.log 2>&1
 done
done
