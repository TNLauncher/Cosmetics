#!/usr/bin/env bash
# Run only against the local Moto service with an ephemeral signing key.
set -euo pipefail
cd "$(dirname "$0")"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/content"
cp -r build.mjs convert.mjs source publish.sh "$work/content/"
cd "$work"
openssl genpkey -algorithm ED25519 -out test.pem
openssl pkey -in test.pem -pubout -out catalog.pub
export S3_ENDPOINT=http://127.0.0.1:9000 S3_BUCKET="tn-test-$RANDOM-$$"
export AWS_ACCESS_KEY_ID=test AWS_SECRET_ACCESS_KEY=test AWS_DEFAULT_REGION=us-east-1
s3=(aws --endpoint-url "$S3_ENDPOINT" s3api)
"${s3[@]}" create-bucket --bucket "$S3_BUCKET"
echo keep >texture
"${s3[@]}" put-object --bucket "$S3_BUCKET" --key textures/test --body texture
"${s3[@]}" put-object --bucket "$S3_BUCKET" --key accessories/catalog.json --body texture
publish() {
    jq --argjson revision "$1" '.revision = $revision' content/source/items.json >items.json
    mv items.json content/source/items.json
    ./content/publish.sh <test.pem
}
publish 1
"${s3[@]}" get-object --bucket "$S3_BUCKET" --key accessories/catalog-pets.json first.json
key=$(jq -er '.data | @base64d | fromjson | "accessories/assets/\(.items[0].sha256).json"' first.json)
"${s3[@]}" delete-object --bucket "$S3_BUCKET" --key "$key"
publish 1
"${s3[@]}" get-object --bucket "$S3_BUCKET" --key "$key" restored
test "$(sha256sum restored | cut -d' ' -f1)" = "$(basename "$key" .json)"
publish 2
export SERIALIZED_CATALOG_WRITE=true
publish 3
if publish 1; then echo "Accepted a rollback" >&2; exit 1; fi
"${s3[@]}" get-object --bucket "$S3_BUCKET" --key accessories/catalog-pets.json index.json
jq -er '.data | @base64d | fromjson | select(.revision == 3)' index.json >current.json
printf '%s\n' accessories/catalog-pets.json accessories/catalog.json textures/test >expected
jq -r '.items[].sha256 | "accessories/assets/\(.).json"' current.json >>expected
"${s3[@]}" list-objects-v2 --bucket "$S3_BUCKET" | jq -r '.Contents[].Key' | sort >actual
sort -u expected | diff -u - actual
"${s3[@]}" get-object --bucket "$S3_BUCKET" --key textures/test stored
cmp texture stored
"${s3[@]}" get-object --bucket "$S3_BUCKET" --key accessories/catalog.json legacy.json
cmp texture legacy.json
# A broken pre-existing model must leave the previous index untouched.
"${s3[@]}" put-object --bucket "$S3_BUCKET" --key "$key" --body texture
if publish 3; then echo "Ignored a corrupt asset on retry" >&2; exit 1; fi
if publish 4; then echo "Accepted a corrupt asset" >&2; exit 1; fi
"${s3[@]}" get-object --bucket "$S3_BUCKET" --key accessories/catalog-pets.json unchanged
cmp index.json unchanged
