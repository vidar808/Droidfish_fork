#!/usr/bin/env python3
"""Fail on lint issues that crash or break the app on supported Android versions.

The app's lint configuration does not abort the build (it has many cosmetic
warnings inherited from upstream); this gate fails only on the listed checks."""
import sys
import xml.etree.ElementTree as ET

# Calls to APIs newer than minSdk crash on older devices; super calls and the
# notification permission were real defects found this way.
BLOCKING = {"NewApi", "MissingSuperCall", "WrongConstant", "MissingPermission"}


def main(path):
    issues = []
    for issue in ET.parse(path).getroot().iter("issue"):
        if issue.get("id") in BLOCKING:
            loc = issue.find("location")
            where = f"{loc.get('file', '?').split('/src/')[-1]}:{loc.get('line', '?')}" if loc is not None else "?"
            issues.append(f"{issue.get('id')} {where}: {issue.get('message')}")
    for line in issues:
        print(line)
    print(f"{len(issues)} blocking lint issue(s) ({', '.join(sorted(BLOCKING))})")
    return 1 if issues else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else
                  "droidfish/DroidFishApp/build/reports/lint-results-debug.xml"))
