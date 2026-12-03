#!/usr/bin/env bash
# QJ-TEST-GOVERNANCE-V1 分级测试入口。
# 用法：./scripts/run-tests.sh core|food|exercise|sleep|ai|widget|database|integration|full
set -euo pipefail
TIER="${1:-full}"
case "$TIER" in
  core)
    ./gradlew testDebugUnitTest \
      --tests 'com.qingji.app.domain.AiResultRulesTest' \
      --tests 'com.qingji.app.domain.AiSaveGateTest' \
      --tests 'com.qingji.app.domain.FoodNutritionCalculatorTest' \
      --tests 'com.qingji.app.domain.ExerciseCalculatorTest' \
      --tests 'com.qingji.app.domain.SessionCalorieCalculatorTest' \
      --tests 'com.qingji.app.domain.DailyHealthAggregatorTest' \
      --tests 'com.qingji.app.domain.UnifiedLedgerIdempotencyTest' \
      --tests 'com.qingji.app.domain.FastingRulesTest' \
      --tests 'com.qingji.app.domain.NudgeRuleEngineTest' \
      --tests 'com.qingji.app.data.backup.*' \
      --tests 'com.qingji.app.privacy.*' \
      --tests 'com.qingji.app.data.local.*Migration*' \
      --tests 'com.qingji.app.data.remote.ai.AiRecognitionQualityTest' \
      --tests 'com.qingji.app.ui.viewmodel.AiChatViewModelTest'
    ;;
  food)
    ./gradlew testDebugUnitTest --tests 'com.qingji.app.domain.*Food*' --tests 'com.qingji.app.domain.*Meal*' --tests 'com.qingji.app.domain.*Nutrition*' --tests 'com.qingji.app.domain.Numeric*' --tests 'com.qingji.app.ui.screen.record.*'
    ;;
  exercise)
    ./gradlew testDebugUnitTest --tests 'com.qingji.app.domain.*Exercise*' --tests 'com.qingji.app.domain.*Training*' --tests 'com.qingji.app.domain.*Workout*' --tests 'com.qingji.app.domain.SessionCalorieCalculatorTest' --tests 'com.qingji.app.training.*'
    ;;
  sleep)
    ./gradlew testDebugUnitTest --tests 'com.qingji.app.domain.*Sleep*' --tests 'com.qingji.app.data.repository.*Sleep*' --tests 'com.qingji.app.ui.viewmodel.SleepTrendStatsTest'
    ;;
  ai)
    ./gradlew testDebugUnitTest --tests 'com.qingji.app.ai.*' --tests 'com.qingji.app.data.ai.*' --tests 'com.qingji.app.data.remote.ai.*' --tests 'com.qingji.app.ui.viewmodel.AiChatViewModelTest' --tests 'com.qingji.app.domain.AiAnalysisLauncherTest'
    ;;
  widget)
    ./gradlew testDebugUnitTest --tests 'com.qingji.app.widget.*' --tests 'com.qingji.app.widget.*.*'
    ;;
  database)
    ./gradlew testDebugUnitTest --tests 'com.qingji.app.data.local.*' --tests 'com.qingji.app.data.backup.*'
    ;;
  integration)
    ./gradlew testDebugUnitTest --tests 'com.qingji.app.training.*' --tests 'com.qingji.app.ui.*' --tests 'com.qingji.app.data.*'
    ;;
  full|*)
    ./gradlew testDebugUnitTest
    ;;
esac
