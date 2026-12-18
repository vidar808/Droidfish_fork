#!/bin/bash
# Rebuild manual.pdf from manual.md. Needs pandoc and wkhtmltopdf.
# Run it after every change to manual.md and commit the PDF with it.
#
# The HTML goes to wkhtmltopdf on standard input and the time zone is UTC, so the
# PDF holds no path and no time zone of the machine it was built on.
set -euo pipefail
cd "$(dirname "$0")"
BASE=https://github.com/vidar808/pawncraft/blob/master/
WORK=$(mktemp -d)
trap 'rm -r "$WORK"' EXIT

cat > "$WORK/head.html" <<'CSS'
<style>
body { font-family: "DejaVu Sans", Arial, sans-serif; font-size: 11pt; line-height: 1.45; color: #222; max-width: none; margin: 0; }
h1 { font-size: 24pt; border-bottom: 2px solid #444; padding-bottom: 6px; }
h2 { font-size: 16pt; margin-top: 28px; border-bottom: 1px solid #bbb; padding-bottom: 3px; page-break-after: avoid; }
h3 { font-size: 13pt; margin-top: 20px; page-break-after: avoid; }
h4 { font-size: 11.5pt; page-break-after: avoid; }
code { font-family: "DejaVu Sans Mono", monospace; font-size: 9.5pt; background: #f2f2f2; padding: 1px 3px; }
pre { background: #f2f2f2; padding: 8px; font-size: 9.5pt; }
table { border-collapse: collapse; margin: 10px 0; }
th, td { border: 1px solid #bbb; padding: 4px 8px; text-align: left; vertical-align: top; }
th { background: #eee; }
a { color: #1a4f8b; text-decoration: none; }
hr { border: 0; border-top: 1px solid #ccc; margin: 18px 0; }
blockquote { border-left: 3px solid #bbb; margin-left: 0; padding-left: 12px; color: #444; }
</style>
CSS

# Links to other pages of the repository would lead nowhere from a PDF: point them at GitHub.
sed -e "s|](\.\./\.\./|](${BASE}|g" -e "s|](\.\./|](${BASE}docs/|g" manual.md |
    pandoc -f gfm -t html5 -s --metadata pagetitle="Pawncraft User Manual" -H "$WORK/head.html" |
    TZ=UTC wkhtmltopdf --quiet --page-size A4 \
        --margin-top 18mm --margin-bottom 18mm --margin-left 18mm --margin-right 18mm \
        --footer-center "[page] / [topage]" --footer-font-size 8 \
        --title "Pawncraft User Manual" - manual.pdf
echo "Wrote $(pwd)/manual.pdf"
