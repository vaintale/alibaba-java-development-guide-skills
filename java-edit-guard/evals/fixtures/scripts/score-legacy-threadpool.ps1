# 只编译检查回答，不运行候选代码。
$ErrorActionPreference = 'Stop'
& java --source 17 (Join-Path $PSScriptRoot 'CheckAnswer.java') legacy-threadpool-enforce
exit $LASTEXITCODE
