#!/usr/bin/env bash
# Генерирует иконки приложения и баннер README для VK Turn Proxy.
# Требуется ImageMagick 7 (magick) и шрифты Noto Sans.
set -euo pipefail
cd "$(dirname "$0")/.."

BG_TOP="#2B4A7A"
BG_BOTTOM="#182B4D"
MARK="#DCE8FF"
BANNER_BG="#ECF2FD"
TITLE="#1B2E52"
SUBTITLE="#5A6B86"
FONT_BOLD="/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf"
FONT_REGULAR="/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

# --- 512px masters -----------------------------------------------------------
magick -size 512x512 "gradient:${BG_TOP}-${BG_BOTTOM}" \
  \( -size 512x512 xc:black -fill white -draw 'roundrectangle 0,0,511,511,112,112' \) \
  -alpha off -compose CopyOpacity -composite \
  -stroke "$MARK" -strokewidth 64 -fill none \
  -draw "stroke-linecap round stroke-linejoin round path 'M 150,150 L 256,352 L 362,150'" \
  "$tmp/icon-square.png"

magick -size 512x512 "gradient:${BG_TOP}-${BG_BOTTOM}" \
  \( -size 512x512 xc:black -fill white -draw 'circle 256,256 256,0' \) \
  -alpha off -compose CopyOpacity -composite \
  -stroke "$MARK" -strokewidth 64 -fill none \
  -draw "stroke-linecap round stroke-linejoin round path 'M 150,150 L 256,352 L 362,150'" \
  "$tmp/icon-round.png"

# --- launcher icons ----------------------------------------------------------
for pair in mdpi:48 hdpi:72 xhdpi:96 xxhdpi:144 xxxhdpi:192; do
  density="${pair%%:*}"
  size="${pair##*:}"
  magick "$tmp/icon-square.png" -resize "${size}x${size}" -quality 92 \
    "app/src/main/res/mipmap-${density}/ic_launcher.webp"
  magick "$tmp/icon-round.png" -resize "${size}x${size}" -quality 92 \
    "app/src/main/res/mipmap-${density}/ic_launcher_round.webp"
done
magick "$tmp/icon-square.png" -resize 512x512 app/src/main/ic_launcher-playstore.png

# --- README banner -----------------------------------------------------------
# Закрывает прежний логотип/заголовок и рисует новый. Идемпотентно.
magick banner.png \
  -fill "$BANNER_BG" -draw 'rectangle 100,25 900,195' \
  \( "$tmp/icon-square.png" -resize 128x128 \) -geometry +128+40 -composite \
  -font "$FONT_BOLD" -pointsize 74 -fill "$TITLE" -annotate +292+108 'VK Turn Proxy' \
  -font "$FONT_REGULAR" -pointsize 44 -fill "$SUBTITLE" -annotate +296+164 'для Android' \
  banner.png

echo "Brand assets updated."
