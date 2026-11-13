# Lance moniteur, superviseur et N philosophes SANS Docker (Windows PowerShell).
#   .\scripts\run-local.ps1                 # mode TOKEN, 5 philosophes
#   .\scripts\run-local.ps1 SUPERVISED_UNSAFE 5
# Modes : SPOILED SUPERVISED_NAIVE SUPERVISED_UNSAFE SUPERVISED_LOCKED TOKEN (ZOOKEEPER : ZooKeeper requis sur localhost:2181)
# Prérequis : JDK 21 (JAVA_HOME) ; les jars doivent avoir été construits (mvn package -DskipTests).
# Arrêt : Entrée dans cette fenêtre.
param([string]$Mode = "TOKEN", [int]$N = 5)

$root = Split-Path $PSScriptRoot -Parent
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin\java.exe" } else { "java" }
$logs = Join-Path $root "logs"
New-Item -ItemType Directory -Force $logs | Out-Null

foreach ($m in "monitor-service", "supervisor-service", "philosopher-service") {
    if (-not (Test-Path "$root\$m\target\$m-1.0.0.jar")) {
        Write-Error "Jar manquant : $m. Lancer d'abord : mvn -B package -DskipTests"; exit 1
    }
}

$peers = (0..($N - 1) | ForEach-Object { "http://localhost:$(8081 + $_)" }) -join ","
$procs = @()
$procs += Start-Process $java -ArgumentList "-jar", "`"$root\monitor-service\target\monitor-service-1.0.0.jar`"" `
    -RedirectStandardOutput "$logs\monitor.log" -RedirectStandardError "$logs\monitor.err" -PassThru -WindowStyle Hidden
$procs += Start-Process $java -ArgumentList "-jar", "`"$root\supervisor-service\target\supervisor-service-1.0.0.jar`"",
    "--philo.forks=$N", "--philo.race-window-ms=20" `
    -RedirectStandardOutput "$logs\supervisor.log" -RedirectStandardError "$logs\supervisor.err" -PassThru -WindowStyle Hidden
foreach ($i in 0..($N - 1)) {
    $procs += Start-Process $java -ArgumentList "-jar", "`"$root\philosopher-service\target\philosopher-service-1.0.0.jar`"",
        "--server.port=$(8081 + $i)", "--philo.id=$i", "--philo.count=$N", "--philo.mode=$Mode",
        "--philo.peers=$peers", "--philo.monitor-url=http://localhost:8080" `
        -RedirectStandardOutput "$logs\philosopher-$i.log" -RedirectStandardError "$logs\philosopher-$i.err" -PassThru -WindowStyle Hidden
}

Write-Host "Mode $Mode, $N philosophes. Tableau de bord : http://localhost:8080 (prêt dans ~20 s). Journaux : $logs"
try {
    Read-Host "Entrée pour tout arrêter" | Out-Null
} finally {
    $procs | ForEach-Object { Stop-Process -Id $_.Id -Force -ErrorAction SilentlyContinue }
    Write-Host "Arrêté."
}
