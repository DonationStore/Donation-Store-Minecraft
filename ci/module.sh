#!/usr/bin/env bash
# Builds, tests and smoke tests one plugin. On master it then releases the plugin with the version in <module>/VERSION.
# GitLab CI runs it only when the plugin, common or the build files changed (see .gitlab-ci.yml).
# Usage: ci/module.sh <bukkit|bungeecord|velocity|sponge>
set -euo pipefail

module=$1
version=$(cat "$module/VERSION")
tag="$module-v$version"
name="donation-store-$module"
jar="$name-$version.jar"

# The newest server version that the smoke test of each plugin runs on. GitHub Actions also tests the oldest.
declare -A server=([bukkit]="paper 26.4" [bungeecord]="bungeecord latest"
                   [velocity]="velocity 4.4.1" [sponge]="spongevanilla 26.4")

# The commit to compare with: the target branch in a merge request, the previous push on master.
base=${CI_MERGE_REQUEST_DIFF_BASE_SHA:-${CI_COMMIT_BEFORE_SHA:-}}
released=false
if git rev-parse --quiet --verify "refs/tags/$tag" >/dev/null; then
  released=true
  # A change to the CI alone runs every job. It needs no new version: build and test without a release.
  if [ -z "${base//0/}" ] || ! git diff --quiet "$base" HEAD -- "$module" common pom.xml .mvn; then
    echo "$module changed, but $tag is already released. Raise the version in $module/VERSION."
    # On master this exit code marks the job as a warning (allow_failure in .gitlab-ci.yml), in a merge request as failed.
    exit 3
  fi
  echo "$tag is already released and $module did not change: building and testing without a release."
fi

mvn --batch-mode --no-transfer-progress --projects "$module" --also-make clean verify \
  -Drevision="$version" -Dproject.build.outputTimestamp="$CI_COMMIT_TIMESTAMP"

# shellcheck disable=SC2086 # two words: server name and version
smoke-test/download_server.sh ${server[$module]} server.jar
python3 smoke-test/smoke_test.py "$module" --server server.jar --plugin "$module/target/$jar" --accept-eula --log server.log

if [ "${CI_COMMIT_BRANCH:-}" != master ] || $released; then
  exit 0
fi

# Checked before the first upload, so that a missing variable leaves no half-published release.
: "${S3_ACCESS_KEY_ID:?Set the CI/CD variable S3_ACCESS_KEY_ID: a key that may write downloads/plugins/ in the bucket}"
: "${S3_SECRET_ACCESS_KEY:?Set the CI/CD variable S3_SECRET_ACCESS_KEY}"
: "${PLUGIN_RELEASE_TOKEN:?Set the CI/CD variable PLUGIN_RELEASE_TOKEN: the token the Site expects at /api/plugin-releases}"
: "${SITE_URL:?Set the CI/CD variable SITE_URL, such as https://donationstore.net}"

mkdir release
cp "$module/target/$jar" release/
cp "$module/target/bom.json" "release/$name-$version.cdx.json"
(cd release && sha256sum -- * > SHA256SUMS)

previous=$(git describe --tags --abbrev=0 --match "$module-v*" 2>/dev/null || true)
notes=$(git log --no-merges --max-count=30 --format='%s' ${previous:+"$previous..HEAD"} -- "$module" common pom.xml)

# 1. GitLab package registry: the jar, its SBOM and checksums
package_url="$CI_API_V4_URL/projects/$CI_PROJECT_ID/packages/generic/$name/$version"
for file in release/*; do
  curl --fail-with-body --silent --show-error --header "JOB-TOKEN: $CI_JOB_TOKEN" \
    --upload-file "$file" "$package_url/$(basename "$file")"
done

# 2. S3, where the license page of the Site downloads plugins from
s3_path="plugins/$module/$jar"
curl --fail-with-body --silent --show-error --aws-sigv4 "aws:amz:${S3_REGION:-us-east-1}:s3" \
  --user "$S3_ACCESS_KEY_ID:$S3_SECRET_ACCESS_KEY" --header "x-amz-content-sha256: UNSIGNED-PAYLOAD" \
  --upload-file "release/$jar" "${S3_ENDPOINT:-https://s3.donationstore.net}/${S3_BUCKET:-s3.donationstore.net}/downloads/$s3_path"

# 3. The Site, which then lists the jar on the license page. It ignores a version that it already has.
jq --null-input --arg plugin "$module" --arg version "$version" --arg path "$s3_path" --arg notes "$notes" \
  '{plugin: $plugin, version: $version, path: $path, release_notes: $notes}' |
  curl --fail-with-body --silent --show-error --header "Authorization: Bearer $PLUGIN_RELEASE_TOKEN" \
    --header "Content-Type: application/json" --data @- "$SITE_URL/api/plugin-releases"

# 4. The GitLab release. It creates the tag, so it comes last: a job that failed before it can be retried.
jq --null-input --arg tag "$tag" --arg ref "$CI_COMMIT_SHA" --arg notes "$notes" --arg url "$package_url" \
  --args '{tag_name: $tag, ref: $ref, name: $tag, description: $notes,
           assets: {links: [$ARGS.positional[] | {name: ., url: "\($url)/\(.)", link_type: "package"}]}}' \
  $(cd release && ls) |
  curl --fail-with-body --silent --show-error --header "JOB-TOKEN: $CI_JOB_TOKEN" \
    --header "Content-Type: application/json" --data @- "$CI_API_V4_URL/projects/$CI_PROJECT_ID/releases"
