#!/usr/bin/env bash
# Publish only the freshly signed output of build.mjs. Never sync or delete a prefix.
set -euo pipefail
cd "$(dirname "$0")"
: "${S3_BUCKET:?Set S3_BUCKET}"
aws_args=(--bucket "$S3_BUCKET")
if [[ -n ${S3_ENDPOINT:-} ]]; then
    aws_args+=(--endpoint-url "$S3_ENDPOINT")
fi
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
node build.mjs "$work/release" --sign
cd "$work/release"

# A concurrent publisher must not be able to replace a newer catalog.
condition=(--if-none-match '*')
if etag=$(aws s3api get-object "${aws_args[@]}" --key accessories/catalog-pets.json \
    --query ETag --output text ../old.json 2>../read-error); then
    revision='.data | @base64d | fromjson | .revision'
    old=$(jq -er "$revision" ../old.json)
    new=$(jq -er "$revision" catalog.json)
    if cmp -s catalog.json ../old.json; then
        # A retry can repair missing assets without rewriting the signed index.
        condition=()
    elif ! [[ $old =~ ^[1-9][0-9]{0,9}$ ]] || (( new <= 10#$old )); then
        echo "Increase catalog revision (published $old, requested $new)" >&2
        exit 1
    else
        condition=(--if-match "$etag")
    fi
elif ! grep -Eq 'NoSuchKey|AccessDenied' ../read-error; then
    cat ../read-error >&2
    exit 1
fi

shopt -s nullglob
for asset in assets/*.json; do
    key="accessories/$asset"
    if [[ ${SERIALIZED_CATALOG_WRITE:-} == true ]]; then
        if aws s3api get-object "${aws_args[@]}" --key "$key" ../existing.json > /dev/null 2>../read-error; then
            cmp "$asset" ../existing.json
            continue
        elif ! grep -Eq 'NoSuchKey|AccessDenied' ../read-error; then
            cat ../read-error >&2
            exit 1
        fi
    fi
    if ! aws s3api put-object "${aws_args[@]}" --key "$key" --body "$asset" \
        --content-type application/json --cache-control 'public, max-age=31536000, immutable' \
        --if-none-match '*' > /dev/null 2>../write-error; then
        if ! grep -q '(PreconditionFailed)' ../write-error; then
            cat ../write-error >&2
            exit 1
        fi
        aws s3api get-object "${aws_args[@]}" --key "$key" ../existing.json > /dev/null
        cmp "$asset" ../existing.json
    fi
done
if (( ${#condition[@]} == 0 )); then
    echo "Verified assets for existing catalog revision $new"
    exit 0
fi
catalog=("${aws_args[@]}" --key accessories/catalog-pets.json)
put=(put-object --body catalog.json --content-type application/json --cache-control no-cache)
if [[ ${SERIALIZED_CATALOG_WRITE:-} == true && ${condition[0]} == --if-match ]]; then
    # Buckets.ru lacks If-Match. Only the serialized release job may replace this index.
    aws s3api get-object "${catalog[@]}" ../before.json >/dev/null
    cmp ../old.json ../before.json
    aws s3api "${put[@]}" "${catalog[@]}"
    aws s3api get-object "${catalog[@]}" ../after.json >/dev/null
    cmp catalog.json ../after.json
else
    aws s3api "${put[@]}" "${catalog[@]}" "${condition[@]}"
fi
