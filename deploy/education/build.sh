#!/usr/bin/env bash
set -euo pipefail
task_deploy_dir=$(cd "$(dirname "$0")" && pwd)
task_repo_dir=$(cd "$task_deploy_dir/../.." && pwd)
task_tag=${IMAGE_TAG:-20261026}
cd "$task_repo_dir"
docker buildx version > /dev/null
java -version
mvn -pl yudao-server -am -DskipTests package
(
  cd yudao-ui/yudao-ui-admin-vben-master
  VITE_GLOB_API_URL=/admin-api VITE_AGENT_V2_API_URL=/agent-v2-api \
  VITE_BASE_URL='' VITE_APP_API_ENCRYPT_ENABLE=false \
  VITE_APP_API_ENCRYPT_REQUEST_KEY='' VITE_APP_API_ENCRYPT_RESPONSE_KEY='' \
  pnpm --filter @vben/web-ele build
)
node deploy/education/prepare-frontend.mjs
agent-v2/.venv/bin/python deploy/education/prepare-release.py
cp -R yudao-ui/yudao-ui-admin-vben-master/apps/web-ele/dist deploy/education/staging/frontend-dist
for task_component in server frontend agent reranker; do
  task_image=$task_component
  if [ "$task_component" = agent ]; then task_image=agent-v2; fi
  docker buildx build --platform linux/amd64 --load \
    -t "education-$task_image:$task_tag" \
    -f "deploy/education/$task_component.Dockerfile" deploy/education/staging
done
echo 'Images built. Review tests, then run export-release.py. This command does not deploy or migrate databases.'
