#!/usr/bin/env python3
"""Finds a crash of one app in a `logcat -d -b all` dump (read from standard input). Exits 1 and prints the evidence if there is one.

usage: adb logcat -d -b all | crash_patterns.py <package>

What counts (a crash in the app's process, Java or native, or the system saying that process died):
  * `FATAL EXCEPTION`, then `Process: <package>` within the next lines (a Java crash, on any thread);
  * `Fatal signal N (SIGxxx)` of the app: the line names the process by its comm, the last 15 characters of the package
    (`pid 2436 (amanwtf.kaon.qa)`), never by the package itself. A fatal signal of any other process (the images carry Play
    services and more) is not this app's crash and is ignored;
  * the debuggerd tombstone header `>>> <package> <<<` and `Cmdline: <package>`;
  * `ANR in <package>`;
  * ActivityManager: `Process <package> (pid N) has died` (a deliberate `am force-stop` of the app also logs it: the smoke
    script clears the log after its force-stop, and reads it before any other stop of the app);
  * the events log: `am_crash` / `am_anr` / `am_proc_died` entries for the package.
tools/test_crash_patterns.py runs this against realistic sample lines (tools/ci/samples/).
"""
import re
import sys


def find_crashes(log: str, package: str) -> list:
    pkg = re.escape(package)
    # a package name inside a longer one (io.github.namanwtf.kaon.qa vs ...kaon.qa2) is not this package
    named = rf"(?<![\w.]){pkg}(?![\w.])"
    comm = package[-15:]  # what the kernel and debuggerd call the process: its name cut to the last 15 characters
    lines = log.splitlines()
    found = []
    for i, line in enumerate(lines):
        if "FATAL EXCEPTION" in line:
            window = lines[i + 1:i + 5]
            if any(re.search(rf"Process: {pkg}(?![\w.])", w) for w in window):
                found.append(line.strip())
        elif re.search(rf"Fatal signal \d+ .*\bpid \d+ \({re.escape(comm)}\)", line):
            found.append(line.strip())
        elif re.search(rf">>> {pkg} <<<", line) or re.search(rf"Cmdline: {pkg}\s*$", line.rstrip()):
            found.append(line.strip())
        elif re.search(rf"ANR in {named}", line):
            found.append(line.strip())
        elif re.search(rf"Process {named} \(pid \d+\) has died", line):
            found.append(line.strip())
        elif re.search(r"\b(am_crash|am_anr|am_proc_died)\b", line) and re.search(named, line):
            found.append(line.strip())
    return found


def main(argv) -> int:
    if len(argv) != 2:
        print(__doc__, file=sys.stderr)
        return 2
    found = find_crashes(sys.stdin.read(), argv[1])
    for line in found[:20]:
        print(line)
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
