#!/bin/bash
# Uso: prof-run.sh <etiqueta> <sha-imagen>
# Una corrida de profiling en el pod preview del Rollout del ambiente de pruebas. No promueve; al final NO revierte (lo hace el llamador).
set -u
LABEL=$1; SHA=$2

N=config-server
OUT=./out; mkdir -p $OUT
ACTIVE=config-server-ACTIVE-POD
K="kubectl -n $N --request-timeout=20s"
log(){ echo "$(date -u +%H:%M:%S) [$LABEL] $*"; }

$K patch rollout $N --type json -p "[
 {\"op\":\"replace\",\"path\":\"/spec/template/spec/containers/0/image\",\"value\":\"registry.example.com/$N:$SHA\"},
 {\"op\":\"add\",\"path\":\"/spec/template/spec/containers/0/env/-\",\"value\":{\"name\":\"JAVA_OPTS\",\"value\":\"-XX:StartFlightRecording=delay=150s,duration=300s,filename=/tmp/prof.jfr,settings=profile\"}}]" 2>/dev/null >/dev/null || { log "patch FALLO"; exit 1; }
T0=$(date +%s); log "patch ok, esperando preview"

P=""
for i in $(seq 1 60); do
  P=$($K get pods --no-headers 2>/dev/null | grep -v ACTIVE-HASH | awk '$2=="2/2" && $3=="Running"{print $1}' | head -1)
  [ -n "$P" ] && break
  $K get pods --no-headers 2>/dev/null | grep -v ACTIVE-HASH | grep -q -E "CrashLoop|ImagePull|ErrImage" && { log "preview FALLA"; exit 1; }
  sleep 5
done
[ -z "$P" ] && { log "preview no quedó Ready"; exit 1; }
START=$($K get pod $P -o jsonpath='{.status.containerStatuses[?(@.name=="app")].state.running.startedAt}' 2>/dev/null)
log "preview $P Ready (app startedAt=$START)"

# ventana JFR: desde JVM start+150s hasta +450s. Carga desde ahora hasta +480s.
JS=$(date -j -u -f "%Y-%m-%dT%H:%M:%SZ" "$START" +%s)
BASE=
LOAD="end=\$(( \$(date +%s) + 600 )); n=0; while [ \$(date +%s) -lt \$end ]; do for f in shop.categories-es shop.countries-es shop.brands-en shop.categories-en shop.countries-en shop.categories-pt shop.brands-es shop.countries-pt shop.brands-pt shop.brands-it shop.categories-it shop.countries-it shop.brands-fr shop.categories-fr shop.countries-fr; do wget -q -O /dev/null http://$N-svc-new$BASE/\$f.json && n=\$((n+1)); done; echo \$n > /tmp/load.\$\$; done"
for w in 1 2 3 4; do $K exec $ACTIVE -c app -- sh -c "$LOAD" >/dev/null 2>&1 & done
log "carga iniciada (4 workers)"

cnt(){ $K exec $ACTIVE -c app -- sh -c 'cat /tmp/load.* 2>/dev/null' 2>/dev/null | awk '{s+=$1} END{print s+0}'; }
cpu(){ $K exec $P -c app -- sh -c "grep usage_usec /sys/fs/cgroup/cpu.stat | cut -d' ' -f2" 2>/dev/null; }

# esperar al inicio de la ventana JFR
while [ $(date +%s) -lt $((JS+150)) ]; do sleep 5; done
C1=$(cnt); U1=$(cpu); W1=$(date +%s); log "ventana inicio: req=$C1 cpu_usec=$U1"
while [ $(date +%s) -lt $((JS+450)) ]; do sleep 5; done
C2=$(cnt); U2=$(cpu); W2=$(date +%s); log "ventana fin: req=$C2 cpu_usec=$U2"
REQ=$((C2-C1)); SECS=$((W2-W1)); CPUS=$(( (U2-U1) ))
python3 -c "
req=$REQ; secs=$SECS; cpu_us=$CPUS
print(f'[$LABEL] RESULTADO req={req} seg={secs} rps={req/secs:.1f} cpu_nucleos={cpu_us/1e6/secs:.3f} cpu_ms_por_req={cpu_us/1e3/max(req,1):.3f} lat_media_aprox_ms={4*secs*1000/max(req,1):.2f}')" | tee $OUT/$LABEL.txt

# detener carga
$K exec $ACTIVE -c app -- sh -c 'pkill -f "[s]hop.brands-it shop.categories-it"; sleep 1; rm -f /tmp/load.*' >/dev/null 2>&1
# esperar el archivo JFR (lo escribe al terminar duration)
for i in $(seq 1 24); do $K exec $P -c app -- sh -c 'test -s /tmp/prof.jfr' 2>/dev/null && break; sleep 5; done
$K cp -c app $P:/tmp/prof.jfr $OUT/$LABEL.jfr >/dev/null 2>&1
ls -la $OUT/$LABEL.jfr 2>/dev/null && log "JFR copiado" || log "JFR NO copiado"
