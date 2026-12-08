$ErrorActionPreference = 'Stop'
$evidence = 'docs/p0/evidence/env-report.txt'
New-Item -ItemType Directory -Force -Path 'docs/p0/evidence' | Out-Null
"CDAgent environment check $(Get-Date -Format o)" | Out-File -Encoding utf8 $evidence

$required = @(
  @{ Name = 'git';    Command = 'git --version' },
  @{ Name = 'java';   Command = 'java -version' },
  @{ Name = 'mvn';    Command = 'mvn -v' },
  @{ Name = 'node';   Command = 'node -v' },
  @{ Name = 'npm';    Command = 'npm -v' },
  @{ Name = 'docker'; Command = 'docker --version' }
)

$missing = @()
foreach ($item in $required) {
  $output = cmd /c "$($item.Command) 2>&1"
  if ($LASTEXITCODE -eq 0) {
    $first = if ($output -is [array]) { $output[0] } else { $output }
    $line = "[OK]   $($item.Name): $first"
  } else {
    $line = "[MISS] $($item.Name)"
    $missing += $item.Name
  }
  $line | Tee-Object -FilePath $evidence -Append
}

if ($missing.Count -gt 0) {
  "Missing: $($missing -join ', ')" | Tee-Object -FilePath $evidence -Append
  exit 1
}
'All required tools are available.' | Tee-Object -FilePath $evidence -Append
exit 0
