#!/usr/bin/env bash
# Se ejecuta en la EC2 (vía SSH desde GitHub Actions). Es idempotente: se puede correr las veces que sea necesario.
set -euo pipefail
: "${REPOSITORIO:?falta REPOSITORIO}" "${TAG:?falta TAG}" "${S3_BUCKET:?falta S3_BUCKET}" "${EFS_DNS:?falta EFS_DNS}"
: "${JWT_ISSUER_URI:?falta JWT_ISSUER_URI}" "${JWT_JWK_SET_URI:?falta JWT_JWK_SET_URI}" "${JWT_AUDIENCE:?falta JWT_AUDIENCE}"
: "${JWT_ROL_CLAIM:?falta JWT_ROL_CLAIM}" "${JWT_USUARIO_CLAIM:?falta JWT_USUARIO_CLAIM}"
: "${DB_URL:?falta DB_URL}" "${DB_USERNAME:?falta DB_USERNAME}" "${DB_PASSWORD:?falta DB_PASSWORD}"
: "${RABBITMQ_USER:?falta RABBITMQ_USER}" "${RABBITMQ_PASSWORD:?falta RABBITMQ_PASSWORD}"

RED=eventos-net
RABBIT=rabbitmq
RABBIT_MEMORIA=400m
RABBIT_IMAGEN=rabbitmq:4.4.1-management
MONTAJE=/mnt/efs
OPCIONES_NFS=nfsvers=4.1,rsize=1048576,wsize=1048576,hard,timeo=600,retrans=2,noresvport

echo "== 1. Docker y cliente NFS"
command -v docker >/dev/null || { sudo dnf install -y docker; sudo systemctl enable --now docker; }
command -v mount.nfs4 >/dev/null || sudo dnf install -y nfs-utils

echo "== 2. EFS montado en $MONTAJE"
sudo mkdir -p "$MONTAJE"
if ! mountpoint -q "$MONTAJE"; then
  sudo mount -t nfs4 -o "$OPCIONES_NFS" "$EFS_DNS:/" "$MONTAJE"
fi
# Montaje persistente: vuelve solo si el laboratorio reinicia la instancia
if ! grep -q " $MONTAJE nfs4 " /etc/fstab; then
  echo "$EFS_DNS:/ $MONTAJE nfs4 $OPCIONES_NFS,_netdev,nofail 0 0" | sudo tee -a /etc/fstab >/dev/null
fi
sudo chown 1000:1000 "$MONTAJE"
df -h "$MONTAJE"

echo "== 3. RabbitMQ en un contenedor"
sudo docker network inspect "$RED" >/dev/null 2>&1 || sudo docker network create "$RED" >/dev/null
# Se crea una sola vez: los despliegues siguientes conservan las colas y sus mensajes (volumen rabbitmq-datos).
# Con 280 MB en uso deja de aceptar mensajes, antes de llegar al límite de memoria del contenedor.
# El puerto 5672 no se publica. La consola (15672) solo escucha en la propia EC2.
memoria_actual=$(sudo docker container inspect "$RABBIT" --format '{{.HostConfig.Memory}}' 2>/dev/null || echo 0)
if [ "$memoria_actual" -ne 0 ] && [ "$memoria_actual" -ne $((${RABBIT_MEMORIA%m} * 1024 * 1024)) ]; then
  echo "Se recrea el contenedor con $RABBIT_MEMORIA de memoria; las colas quedan en el volumen"
  sudo docker stop "$RABBIT" >/dev/null
  sudo docker rm "$RABBIT" >/dev/null
fi
if ! sudo docker container inspect "$RABBIT" >/dev/null 2>&1; then
  sudo docker run -d --name "$RABBIT" --hostname "$RABBIT" --network "$RED" --restart unless-stopped \
    --memory "$RABBIT_MEMORIA" -e RABBITMQ_SERVER_ADDITIONAL_ERL_ARGS="-rabbit vm_memory_high_watermark {absolute,293601280}" \
    -p 127.0.0.1:15672:15672 \
    -v rabbitmq-datos:/var/lib/rabbitmq \
    -e RABBITMQ_DEFAULT_USER="$RABBITMQ_USER" \
    -e RABBITMQ_DEFAULT_PASS="$RABBITMQ_PASSWORD" \
    "$RABBIT_IMAGEN"
fi
sudo docker start "$RABBIT" >/dev/null
# Sin docker exec: si corre antes que el servidor, crea la cookie de Erlang con otro dueño y RabbitMQ no arranca
for intento in $(seq 1 40); do
  if curl -fsS -o /dev/null http://127.0.0.1:15672/ 2>/dev/null; then
    echo "RabbitMQ disponible"
    break
  fi
  if [ "$intento" -eq 40 ]; then
    echo "RabbitMQ no respondió a tiempo" >&2
    sudo docker logs --tail 40 "$RABBIT" >&2
    exit 1
  fi
  sleep 3
done

echo "== 4. Imágenes de la versión $TAG"
if [ -n "${DH_TOKEN:-}" ]; then
  echo "$DH_TOKEN" | sudo docker login -u "$REPOSITORIO" --password-stdin >/dev/null
fi
for servicio in eventos-service bff-service eventos-frontend; do
  sudo docker pull -q "$REPOSITORIO/$servicio:$TAG"
done
sudo docker logout >/dev/null 2>&1 || true

# ejecutar <contenedor> <memoria> <puerto de la EC2:puerto del contenedor> [opciones de docker run]
ejecutar() {
  local nombre=$1 memoria=$2 puertos=$3
  shift 3
  sudo docker rm -f "$nombre" >/dev/null 2>&1 || true
  sudo docker run -d --name "$nombre" --network "$RED" --restart unless-stopped \
    --memory "$memoria" -p "$puertos" "$@" "$REPOSITORIO/$nombre:$TAG" >/dev/null
}

# esperar <contenedor> <url>
esperar() {
  for intento in $(seq 1 40); do
    if curl -fsS -o /dev/null "$2" 2>/dev/null; then
      echo "$1 disponible"
      return
    fi
    sleep 3
  done
  echo "$1 no respondió a tiempo" >&2
  sudo docker logs --tail 80 "$1" >&2
  exit 1
}

# Configuración que comparten los dos microservicios
COMUN=(
  -e DB_URL="$DB_URL" -e DB_USERNAME="$DB_USERNAME" -e DB_PASSWORD="$DB_PASSWORD"
  -e RABBITMQ_HOST="$RABBIT" -e RABBITMQ_USER="$RABBITMQ_USER" -e RABBITMQ_PASSWORD="$RABBITMQ_PASSWORD"
  -e JWT_ISSUER_URI="$JWT_ISSUER_URI" -e JWT_JWK_SET_URI="$JWT_JWK_SET_URI" -e JWT_AUDIENCE="$JWT_AUDIENCE"
  -e JWT_ROL_CLAIM="$JWT_ROL_CLAIM" -e JWT_USUARIO_CLAIM="$JWT_USUARIO_CLAIM"
)

echo "== 5. Contenedores"
ejecutar eventos-service 650m 8080:8080 "${COMUN[@]}" \
  -v "$MONTAJE":/app/efs -e S3_BUCKET="$S3_BUCKET" -e AWS_REGION=us-east-1
esperar eventos-service http://localhost:8080/actuator/health

ejecutar bff-service 450m 8081:8081 "${COMUN[@]}" -e EVENTOS_URL=http://eventos-service:8080
esperar bff-service http://localhost:8081/actuator/health

ejecutar eventos-frontend 64m 8082:80
esperar eventos-frontend http://localhost:8082/app/

echo "== 6. Resultado"
sudo docker ps
sudo docker stats --no-stream --format 'table {{.Name}}\t{{.MemUsage}}'
sudo docker image prune -f >/dev/null
