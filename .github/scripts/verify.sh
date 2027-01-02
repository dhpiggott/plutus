#!/usr/bin/env bash

# The whole verification story for this repo: formatting and imports are
# clean, every module still compiles, the tests pass, the sources are in the
# order DefinitionOrder decides, and every module declares each library it
# compiles against rather than leaning on one that only arrives transitively.
# The rows resolve different transitives and run different codegen, so a
# change that compiles on one can fail on the other, and the tests run on both
# for the same reason: each row reaches sqlite3 and the machine's time zone its
# own way.
#
# A bare `compile` and `test` rather than naming main3 and mainNative3: the
# root project aggregates every row, so this covers the same ground and keeps
# working when projectMatrix adds one.

set -euo pipefail

cd "$(dirname "$0")/../.."

# scalafmtCheckAll skips build.sbt and project/, which .scalafmt.conf has a
# dedicated sbt1 fileOverride for; scalafmtSbtCheck is what covers those.
sbt --batch --no-colors \
  scalafmtCheckAll \
  scalafmtSbtCheck \
  compile \
  test \
  "scalafixAll --check" \
  undeclaredCompileDependenciesTest
