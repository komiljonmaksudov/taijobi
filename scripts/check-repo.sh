#!/usr/bin/env bash
# Repo rules that used to live as prose in CLAUDE.md, checked instead.
#
#   scripts/check-repo.sh                 all file checks
#   scripts/check-repo.sh --msg FILE      one commit message (commit-msg hook)
#   scripts/check-repo.sh --range A..B    every commit message in a range (CI)
#
# Exits non-zero with one line per problem.

set -uo pipefail
cd "$(dirname "$0")/.."
fail=0
problem() { echo "check-repo: $*" >&2; fail=1; }

# Conventional commits, optional scope. Release commits from release.sh.
# No AI attribution lines: commits are the user's (their rule, 2026-12).
check_msg() { # $1 = message text, $2 = label
	local subject
	subject=$(printf '%s\n' "$1" | head -1)
	if ! printf '%s' "$subject" | grep -qE '^((feat|fix|refactor|chore|docs|style|perf|test|build|ci)(\([a-z0-9/-]+\))?!?: .{3,}|release: v[0-9]+\.[0-9]+\.[0-9]+)$'; then
		problem "$2: subject must be 'type(scope): description' (feat fix refactor chore docs style perf test build ci): $subject"
	fi
	if printf '%s\n' "$1" | grep -qiE '^co-authored-by:.*(claude|anthropic|noreply@anthropic|openai|copilot)|generated with \[?claude'; then
		problem "$2: no AI attribution lines in commit messages"
	fi
}

case "${1:-}" in
--msg)
	check_msg "$(grep -v '^#' "$2")" "commit message"
	exit $fail
	;;
--range)
	for sha in $(git rev-list --no-merges "$2"); do
		check_msg "$(git log -1 --format=%B "$sha")" "${sha:0:7}"
	done
	exit $fail
	;;
esac

# 1. Every function libtaijobi.h declares exists (else iOS fails to link).
exports=$(grep -ohE '(export fn |\.name = ")hanzi_[a-z_0-9]+' libtaijobi/src/root.zig | grep -oE 'hanzi_[a-z_0-9]+' | sort -u)
for fn in $(grep -oE '\bhanzi_[a-z_0-9]+[[:space:]]*\(' libtaijobi/include/libtaijobi.h | grep -oE 'hanzi_[a-z_0-9]+' | sort -u); do
	grep -qx "$fn" <<<"$exports" || problem "libtaijobi.h declares $fn, which root.zig doesn't export"
done

# 2. No build outputs in git (F-Droid builds from source). Test fixtures and
#    the Gradle wrapper are the only binaries allowed.
git ls-files | grep -E '\.(so|a|dylib|wasm|apk|aab|bin|jar|xcframework)$' |
	grep -vE '^(libtaijobi/src/test_data/[^/]+\.bin|taijobi-android/gradle/wrapper/gradle-wrapper\.jar)$' |
	while read -r f; do echo "check-repo: build output in git: $f" >&2; echo x; done | grep -q x && fail=1

# 3. zig fmt in every Zig project.
for dir in libtaijobi taijobi-sync-zig taijobi-mcp; do
	out=$(cd "$dir" && zig fmt --check src build.zig 2>&1) || problem "zig fmt in $dir: $out"
done

exit $fail
