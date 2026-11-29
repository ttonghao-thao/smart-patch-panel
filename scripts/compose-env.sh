#!/usr/bin/env bash

init_compose() {
  local project_dir env_file
  project_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
  env_file="${1:-${ENV_FILE:-$project_dir/.env}}"
  if [[ "$env_file" != /* ]]; then
    env_file="$PWD/$env_file"
  fi
  if [[ ! -f "$env_file" || ! -r "$env_file" ]]; then
    printf 'Missing or unreadable deployment env file: %s\n' "$env_file" >&2
    return 1
  fi
  if ! command -v python3 >/dev/null; then
    printf 'Python 3 is required to read the resolved Compose configuration.\n' >&2
    return 1
  fi

  cd -- "$project_dir" || return
  compose=(docker compose --env-file "$env_file")
}

read_compose_json() {
  "${compose[@]}" config --format json | python3 -c "$1"
}
