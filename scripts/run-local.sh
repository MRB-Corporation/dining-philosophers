#!/usr/bin/env bash
# Lance moniteur, superviseur et N philosophes SANS Docker (java + Maven requis).
#   ./scripts/run-local.sh TOKEN 5
# Modes : SPOILED SUPERVISED_NAIVE SUPERVISED_UNSAFE SUPERVISED_LOCKED TOKEN ZOOKEEPER (ZooKeeper sur localhost:2181)
set -euo pipefail
MODE=${1:-TOKEN}
N=${2:-5}
cd "$(dirname "$0")/.."
mvn -q -B package -DskipTests
mkdir -p logs
PEERS=""
for i in $(seq 0 $((N-1))); do PEERS="${PEERS:+$PEERS,}http://localhost:$((8081+i))"; done

java -jar monitor-service/target/monitor-service-1.0.0.jar > logs/monitor.log 2>&1 &
java -jar supervisor-service/target/supervisor-service-1.0.0.jar --philo.forks="$N" --philo.race-window-ms=20 > logs/supervisor.log 2>&1 &
for i in $(seq 0 $((N-1))); do
  java -jar philosopher-service/target/philosopher-service-1.0.0.jar \
    --server.port=$((8081+i)) --philo.id="$i" --philo.count="$N" --philo.mode="$MODE" \
    --philo.peers="$PEERS" --philo.monitor-url=http://localhost:8080 > "logs/philosopher-$i.log" 2>&1 &
done
echo "Moniteur : http://localhost:8080  (Ctrl+C pour tout arrêter)"
trap 'kill $(jobs -p) 2>/dev/null' EXIT
wait
