#!/bin/sh
# Prepended to the shaded jar. `exec` is required: sh must never read past the
# last line into the zip data.
if command -v mise >/dev/null 2>&1; then
	exec mise exec java@temurin-25 -- java -jar "$0" "$@"
fi
exec java -jar "$0" "$@"
