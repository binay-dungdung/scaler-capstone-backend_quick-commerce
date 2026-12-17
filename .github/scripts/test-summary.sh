#!/usr/bin/env bash
# Adds up the Surefire reports of every module and prints a Markdown table (one row per module, then the total), for
# the CI job summary. Each failed or broken test is listed under the table by class and method. When the build got as
# far as JaCoCo's report for the whole app, a second table shows line and branch coverage per module.
set -euo pipefail

total_tests=0 total_failures=0 total_errors=0 total_skipped=0
rows=""
failed=""

for reports in */target/surefire-reports; do
    [[ -d "$reports" ]] || continue
    module="${reports%%/*}"
    tests=0 failures=0 errors=0 skipped=0
    for report in "$reports"/TEST-*.xml; do
        [[ -f "$report" ]] || continue
        # The first line after the XML declaration is <testsuite ... tests="n" failures="n" errors="n" skipped="n">
        suite="$(grep -m1 -o '<testsuite [^>]*>' "$report")"
        attribute() { sed -n "s/.* $1=\"\([0-9]*\)\".*/\1/p" <<< "$suite"; }
        tests=$((tests + $(attribute tests)))
        failures=$((failures + $(attribute failures)))
        errors=$((errors + $(attribute errors)))
        skipped=$((skipped + $(attribute skipped)))
        # A <testcase> followed by a <failure> or <error> element is a test that did not pass
        failed+="$(awk '
            /<testcase / { match($0, /name="[^"]*"/); name = substr($0, RSTART + 6, RLENGTH - 7)
                           match($0, /classname="[^"]*"/); class = substr($0, RSTART + 11, RLENGTH - 12) }
            /<(failure|error)[ >]/ { print "- `" class "." name "`" }' "$report")"$'\n'
    done
    rows+="| $module | $tests | $failures | $errors | $skipped |"$'\n'
    total_tests=$((total_tests + tests)) total_failures=$((total_failures + failures))
    total_errors=$((total_errors + errors)) total_skipped=$((total_skipped + skipped))
done

echo "### Tests"
echo
echo "| Module | Tests | Failures | Errors | Skipped |"
echo "| --- | ---: | ---: | ---: | ---: |"
printf '%s' "$rows"
echo "| **Total** | **$total_tests** | **$total_failures** | **$total_errors** | **$total_skipped** |"
failed="$(grep -v '^$' <<< "$failed" | sort -u || true)"
if [[ -n "$failed" ]]; then
    echo
    echo "Did not pass:"
    echo
    echo "$failed"
fi

coverage=quick-commerce-server/target/site/jacoco-aggregate/jacoco.csv
if [[ -f "$coverage" ]]; then
    echo
    echo "### Coverage"
    echo
    echo "| Module | Lines | Branches |"
    echo "| --- | ---: | ---: |"
    # Columns: GROUP (the module), PACKAGE, CLASS, then missed and covered counts for instructions, branches, lines...
    awk -F, '
        function percent(missed, covered) {
            return (missed + covered) ? sprintf("%.1f%%", 100 * covered / (missed + covered)) : "-"
        }
        NR > 1 { sub(/.*\//, "", $1)
                 lm[$1] += $8; lc[$1] += $9; bm[$1] += $6; bc[$1] += $7
                 tlm += $8; tlc += $9; tbm += $6; tbc += $7 }
        END { for (m in lm) print "| " m " | " percent(lm[m], lc[m]) " | " percent(bm[m], bc[m]) " |" | "sort"
              close("sort")
              print "| **Total** | **" percent(tlm, tlc) "** | **" percent(tbm, tbc) "** |" }' "$coverage"
fi
