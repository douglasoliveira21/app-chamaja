#!/bin/sh
# Volumes montados pelo servidor costumam pertencer ao root. Ajusta a pasta de fotos
# e então executa a aplicação com um usuário sem privilégios.
set -e
dir="${UPLOAD_DIR:-/app/uploads}"
if [ "$(id -u)" = 0 ]; then
  mkdir -p "$dir"
  [ "$(stat -c %U "$dir")" = node ] || chown -R node:node "$dir"
  exec su-exec node "$@"
fi
exec "$@"
