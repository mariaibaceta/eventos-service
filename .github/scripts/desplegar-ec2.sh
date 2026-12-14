#!/usr/bin/env bash
# Se ejecuta en la EC2 (vía SSH desde GitHub Actions). Es idempotente: se puede correr las veces que sea necesario.
set -euo pipefail
: "${IMAGEN:?falta IMAGEN}" "${TAG:?falta TAG}" "${S3_BUCKET:?falta S3_BUCKET}" "${EFS_DNS:?falta EFS_DNS}"
: "${JWT_ISSUER_URI:?falta JWT_ISSUER_URI}" "${JWT_JWK_SET_URI:?falta JWT_JWK_SET_URI}" "${JWT_AUDIENCE:?falta JWT_AUDIENCE}"
: "${JWT_ROL_CLAIM:?falta JWT_ROL_CLAIM}" "${JWT_USUARIO_CLAIM:?falta JWT_USUARIO_CLAIM}"
: "${DB_URL:?falta DB_URL}" "${DB_USERNAME:?falta DB_USERNAME}" "${DB_PASSWORD:?falta DB_PASSWORD}"
: "${RABBITMQ_USER:?falta RABBITMQ_USER}" "${RABBITMQ_PASSWORD:?falta RABBITMQ_PASSWORD}"

CONTENEDOR=eventos-service
RED=eventos-net
RABBIT=rabbitmq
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
# Con 350 MB en uso deja de aceptar mensajes, antes de llegar al límite de memoria del contenedor.
# El puerto 5672 no se publica. La consola (15672) solo escucha en la propia EC2.
if ! sudo docker container inspect "$RABBIT" >/dev/null 2>&1; then
  sudo docker run -d --name "$RABBIT" --hostname "$RABBIT" --network "$RED" --restart unless-stopped \
    --memory 512m -e RABBITMQ_SERVER_ADDITIONAL_ERL_ARGS="-rabbit vm_memory_high_watermark {absolute,367001600}" \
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

echo "== 4. Contenedor $IMAGEN:$TAG"
if [ -n "${DH_TOKEN:-}" ]; then
  echo "$DH_TOKEN" | sudo docker login -u "$DH_USER" --password-stdin >/dev/null
fi
sudo docker pull "$IMAGEN:$TAG"
sudo docker logout >/dev/null 2>&1 || true
sudo docker rm -f "$CONTENEDOR" >/dev/null 2>&1 || true
sudo docker run -d --name "$CONTENEDOR" --network "$RED" --restart unless-stopped \
  --memory 900m -p 8080:8080 \
  -v "$MONTAJE":/app/efs \
  -e S3_BUCKET="$S3_BUCKET" \
  -e AWS_REGION=us-east-1 \
  -e DB_URL="$DB_URL" \
  -e DB_USERNAME="$DB_USERNAME" \
  -e DB_PASSWORD="$DB_PASSWORD" \
  -e RABBITMQ_HOST="$RABBIT" \
  -e RABBITMQ_USER="$RABBITMQ_USER" \
  -e RABBITMQ_PASSWORD="$RABBITMQ_PASSWORD" \
  -e JWT_ISSUER_URI="$JWT_ISSUER_URI" \
  -e JWT_JWK_SET_URI="$JWT_JWK_SET_URI" \
  -e JWT_AUDIENCE="$JWT_AUDIENCE" \
  -e JWT_ROL_CLAIM="$JWT_ROL_CLAIM" \
  -e JWT_USUARIO_CLAIM="$JWT_USUARIO_CLAIM" \
  "$IMAGEN:$TAG"

echo "== 5. Verificación"
for intento in $(seq 1 40); do
  if curl -fsS http://localhost:8080/actuator/health; then
    echo
    sudo docker ps
    sudo docker image prune -f >/dev/null
    exit 0
  fi
  sleep 3
done
echo "La aplicación no respondió a tiempo" >&2
sudo docker logs --tail 80 "$CONTENEDOR" >&2
exit 1
