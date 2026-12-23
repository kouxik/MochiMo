#!/bin/bash
set -eu
mkdir -p build
ffmpeg -loglevel error -i res/drawable-nodpi/sky.png -pix_fmt yuv420p -f rawvideo -y build/sky.yuv
cargo test --lib illustration -- --ignored --nocapture
