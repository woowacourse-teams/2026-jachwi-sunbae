#!/usr/bin/env bash
set -euo pipefail
TARGET=${1:?배포 환경이 필요하다.}
DIST_DIR=${2:?dist 경로가 필요하다.}
INDEX=${DIST_DIR}/index.html
[[ -s $INDEX ]]
case "$TARGET" in
    dev)
        NOINDEX='<meta name="robots" content="noindex, nofollow" />'
        if ! grep -Fq "$NOINDEX" "$INDEX"; then
            sed -i.bak "s|<head>|<head>$NOINDEX|" "$INDEX"
            rm -f "$INDEX.bak"
        fi
        grep -Fq "$NOINDEX" "$INDEX" || { echo 'dev index.html에 noindex를 넣지 못했다.' >&2; exit 1; }
        # 크롤러가 검색 제외 태그를 읽을 수 있게 한다.
        printf 'User-agent: *\nAllow: /\n' > "${DIST_DIR}/robots.txt"
        rm -f "${DIST_DIR}/sitemap.xml"
        ;;
    prod)
        if grep -Eqi '<meta[^>]+name="robots"[^>]+noindex' "$INDEX"; then
            echo '운영 index.html에 noindex가 들어 있다.' >&2
            exit 1
        fi
        ;;
    *) echo '배포 환경은 prod 또는 dev여야 한다.' >&2; exit 1 ;;
esac
