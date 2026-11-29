#!/usr/bin/env bash

# Temporary: what the published DefinitionOrder rule would change in this
# branch's sources. Put back to the default before the branch merges.

set -euo pipefail

cd "$(dirname "$0")/../.."

sbt --batch --no-colors scalafixAll || true
git --no-pager diff
