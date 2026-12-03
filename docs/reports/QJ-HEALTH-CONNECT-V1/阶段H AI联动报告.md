# 阶段H AI联动报告

`QingJiRepository.buildDailyFacts()` 在 AI 管家事实文本中加入 Health Connect 每日快照：来源、步数、活动消耗、运动会话、睡眠。

明确标注“该汇总独立保存，不与其他运动消耗重复累计”。无快照时不输出外部健康数据字段，AI 不会把缺失解释为 0。未通过 AI 直接修改原始健康记录。
