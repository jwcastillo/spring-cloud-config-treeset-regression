#!/bin/bash
# Uso: run.sh <etiqueta> <ttl>   (ttl=0s apaga la caché)
set -u
LABEL=$1; TTL=$2
L=.
JAR=./config-server.jar
JAVA=$(ls -d ~/.asdf/installs/java/temurin-25*/ | head -1)bin/java
BASE=http://localhost:18080
log(){ echo "$(date -u +%H:%M:%S) [$LABEL] $*"; }

# HOME aislado: la lib escribe $HOME/.ssh/id_rsa y known_hosts si Git está activo.
rm -rf $L/home/.ssh $L/clone; git clone -q -b develop file://$L/srcrepo $L/clone
HOME=$L/home GIT_REPO_PATH=$L/clone DEPLOY_ENVIRONMENT=local \
GIT_PRIVATE_KEY="$(cat $L/dummy)" GIT_HOST_KEY="localhost $(cut -d" " -f1,2 $L/dummy.pub)" \
"$JAVA" -Xmx1004m -XX:+UseG1GC -jar "$JAR" \
  --spring.profiles.active=local --server.port=18080 \
  --spring.cloud.config.server.git.uri=file://$L/srcrepo \
  --i18n.json-response-cache.ttl="$TTL" > $L/app-$LABEL.log 2>&1 &
PID=$!
log "pid=$PID, esperando carga a Redis"
for i in $(seq 1 90); do
  grep -q 'Finish loading' $L/app-$LABEL.log && break
  kill -0 $PID 2>/dev/null || { log "la app terminó"; tail -40 $L/app-$LABEL.log; exit 1; }
  sleep 2
done
grep -q 'Finish loading' $L/app-$LABEL.log || { log "sin carga a Redis"; grep -E "ERROR|Exception|APPLICATION FAILED" $L/app-$LABEL.log | head; kill $PID; exit 1; }
log "$(grep -o 'filesFound=\"[0-9]*\"' $L/app-$LABEL.log | head -1)"

cat > $L/load.js <<'EOF'
import http from 'k6/http';
import { check } from 'k6';
const files = ['shop.categories-es','shop.countries-es','shop.brands-en','shop.categories-en','shop.countries-en','shop.categories-pt','shop.brands-es','shop.countries-pt','shop.brands-pt','shop.brands-it','shop.categories-it','shop.countries-it','shop.brands-fr','shop.categories-fr','shop.countries-fr'];
export const options = { vus: 4, duration: __ENV.DUR, summaryTrendStats: ['avg','p(50)','p(95)','p(99)'] };
export default function () {
  const f = files[Math.floor(Math.random() * files.length)];
  const r = http.get(`${__ENV.BASE}/${f}.json`);
  check(r, { '200': (x) => x.status === 200, 'hit': (x) => x.headers['X-Config-Cache'] === 'HIT' });
}
EOF
k6 run -q -e BASE=$BASE -e DUR=20s $L/load.js > /dev/null 2>&1   # calentamiento
C1=$(ps -o cputime= -p $PID | awk -F'[:.]' '{print ($1*60+$2)+$3/100}')
k6 run -q -e BASE=$BASE -e DUR=60s --summary-export $L/k6-$LABEL.json $L/load.js > $L/k6-$LABEL.txt 2>&1
C2=$(ps -o cputime= -p $PID | awk -F'[:.]' '{print ($1*60+$2)+$3/100}')
python3 - "$L/k6-$LABEL.json" "$C1" "$C2" "$LABEL" <<'EOF' | tee $L/result-$LABEL.txt
import json,sys
d=json.load(open(sys.argv[1])); m=d['metrics']; c1,c2=float(sys.argv[2]),float(sys.argv[3])
n=m['http_reqs']['count']; dur=m['http_req_duration']; chk=m['checks']
hits=[v for k,v in d['root_group']['checks'].items() if k=='hit'][0]
print(f"[{sys.argv[4]}] req={n} rps={m['http_reqs']['rate']:.0f} cpu_s={c2-c1:.1f} cpu_ms_por_req={1000*(c2-c1)/n:.3f} "
      f"lat avg={dur['avg']:.2f} p50={dur['p(50)']:.2f} p95={dur['p(95)']:.2f} p99={dur['p(99)']:.2f} ms "
      f"kb_por_resp={m['data_received']['count']/n/1024:.0f} hits={hits['passes']}/{hits['passes']+hits['fails']} err={m['http_req_failed']['passes'] if 'passes' in m['http_req_failed'] else m['http_req_failed'].get('value')}")
EOF
kill $PID; wait $PID 2>/dev/null; log "fin"
