#!/usr/bin/env python3
"""轻记食物库清炒校库（2026-12-29，v1.5.9 剩余队列，mulin 已批准）。

审计清单：~/workspace/your_files/qingji-qingchao-audit-2026-12-29.md
（仓库外确认件；本脚本内嵌逐组结论，执行前逐条与库内核对，对不上直接报错不写库）。

口径：
- A 组同名多条已有 CNFCT-APPROX 正常锚点：OmniFood8K 高值条校至锚点
  （沿用 2026-12-26 清炒上海青先例，保留条目与默认克重，不删条、总数不变）。
- B 组单条纯素清炒异常高值：按库内生鲜基础值 / 同类熟菜锚点 + 清炒吸油
  脂肪约 3~3.5g/100g（与 CNFCT 清炒锚点脂肪 2.5~3.5g 一致）折算，
  热量按 4*蛋白 + 9*脂肪 + 4*碳水 复核取整；不编造精确值，source_note 留痕。
- C 组含肉蛋豆制品高值（鹌鹑蛋/包浆豆腐/炸猪皮/豆泡）密度可能真实，不动。
- 其余清炒（<=150 千卡且脂肪<=12g）不动。英文名/别名不改，清淡保留估算与
  手动搜索降权逻辑不改（校后条目不再命中异常阈值，自动恢复正常排序）。

用法（仓库根目录）：python3 tools/food_import/calibrate_qingchao_2026_12_29.py
同时必须把 FoodCatalogDatabase.CATALOG_VERSION 改掉，手机才会删旧库拷新库。
"""
import sqlite3
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DB = ROOT / "app/src/main/assets/database/food_catalog.db"

# (food_id, 名称, 原千卡约值, 新千卡, 新蛋白, 新脂肪, 新碳水, 依据)
CALIBRATIONS = [
    # A 组：同名锚点
    (100683, "清炒生菜", 106.0, 42.0, 1.5, 2.5, 3.5, "同名锚点 id=100124 CNFCT 42千卡"),
    (100670, "清炒空心菜", 165.8, 58.0, 2.2, 3.5, 5.0, "同名锚点 id=100120 CNFCT 58千卡"),
    (100741, "清炒菠菜", 458.9, 55.0, 2.8, 3.0, 4.0, "同名锚点 id=100119 CNFCT 55千卡"),
    (100679, "清炒藕片", 215.0, 82.0, 2.0, 1.5, 15.0, "同名锚点 id=100148 CNFCT 82千卡"),
    (100680, "清炒豆角", 160.0, 72.0, 2.8, 3.0, 8.0, "同名锚点 id=100136 CNFCT 72千卡"),
    # B 组：生鲜基础值/同类锚点 + 吸油折算
    (100771, "清炒白豆角", 556.1, 72.0, 2.8, 3.0, 8.0, "同类锚点清炒豆角 CNFCT 72千卡"),
    (100772, "清炒南瓜花", 545.4, 52.0, 1.7, 3.0, 4.1, "花菜类按南瓜尖同类口径，脂肪校至吸油量级"),
    (100775, "清炒油菜尖", 482.8, 52.0, 1.8, 3.2, 3.8, "油菜(生)25千卡/蛋白1.8/碳水3.8 + 吸油"),
    (100703, "清炒毛豆", 455.2, 150.0, 13.0, 6.5, 10.0, "毛豆(煮)131千卡/蛋白13/脂肪5/碳水10 + 吸油"),
    (100786, "清炒羽衣甘蓝", 438.6, 65.0, 3.5, 3.0, 6.0, "叶菜类锚点区间上沿（蛋白高于普通叶菜）"),
    (100676, "清炒玉米粒", 320.6, 139.0, 4.0, 3.5, 22.8, "水煮玉米112千卡/蛋白4/碳水22.8 + 吸油"),
    (100705, "清炒苦瓜", 320.3, 52.0, 1.2, 3.0, 5.0, "苦瓜(生)22千卡/蛋白1/碳水4.9 + 吸油"),
    (100713, "清炒韭菜", 296.0, 57.0, 2.4, 3.2, 4.6, "韭菜生鲜基础值 + 吸油（韭菜炒蛋115含蛋不作锚）"),
    (100780, "清炒次菇", 295.9, 60.0, 2.8, 3.2, 5.0, "菌菇锚点平菇炒青菜60千卡"),
    (100788, "清炒木耳", 268.7, 65.0, 2.0, 3.2, 7.0, "木耳(水发)27千卡、凉拌木耳55千卡 + 吸油"),
    (100748, "清炒金针菇", 227.2, 62.0, 2.4, 3.2, 6.0, "金针菇(鲜)32千卡/蛋白2.4/碳水6 + 吸油"),
    (100677, "清炒胡萝卜片", 221.7, 66.0, 1.0, 3.0, 8.8, "胡萝卜(生)39千卡/蛋白1/碳水8.8 + 吸油"),
    (100738, "清炒老南瓜片", 195.6, 52.0, 0.7, 3.0, 5.3, "南瓜(生)23千卡/蛋白0.7/碳水5.3 + 吸油"),
    (100681, "清炒豆芽", 181.2, 62.0, 3.0, 3.2, 5.0, "同类锚点炒豆芽 CNFCT 62千卡"),
    (100754, "清炒南瓜尖", 170.0, 52.0, 1.7, 3.0, 4.1, "嫩尖类按叶菜锚点，保留原蛋白/碳水量级"),
    (100709, "清炒竹笋", 168.4, 52.0, 2.6, 3.0, 3.6, "竹笋生鲜基础值 + 吸油（芦笋锚点55千卡）"),
    (100784, "清炒娃娃菜", 160.9, 52.0, 2.5, 2.5, 5.0, "同类锚点上汤娃娃菜/蒜蓉娃娃菜52千卡"),
    (100745, "清炒平菇", 160.9, 60.0, 2.8, 3.2, 5.0, "平菇(鲜)24千卡、平菇炒青菜60千卡锚点"),
    (100750, "清炒荠菜", 141.2, 58.0, 2.9, 3.0, 4.7, "荠菜生鲜基础值 + 吸油"),
    (100751, "清炒豌豆苗", 139.1, 55.0, 2.5, 3.0, 4.5, "嫩苗叶菜锚点区间"),
    (100720, "清炒茭白", 138.3, 55.0, 1.2, 3.0, 5.9, "茭白生鲜基础值 + 吸油"),
]

NOTE = "2026-12-29 清炒校库：原{old}千卡/100g 虚高（整份量级/混油样本），按{basis}校每100g"


def main() -> int:
    db = sqlite3.connect(DB)
    db.row_factory = sqlite3.Row
    try:
        total = db.execute("SELECT COUNT(*) FROM food_catalog").fetchone()[0]
        assert total == 1249, f"食物库应为 1249 条，实际 {total}"
        changed = 0
        for fid, name, old_kcal, kcal, protein, fat, carbs, basis in CALIBRATIONS:
            row = db.execute(
                "SELECT * FROM food_catalog WHERE food_id=?", (fid,)
            ).fetchone()
            assert row is not None, f"food_id {fid} 不存在"
            assert row["name"] == name, (fid, row["name"], name)
            already = abs(row["energy_kcal"] - kcal) < 0.01 and abs(row["fat"] - fat) < 0.01
            if not already:
                assert abs(row["energy_kcal"] - old_kcal) < 1.0, (
                    f"{name} 原值 {row['energy_kcal']} 与审计 {old_kcal} 对不上，不写库"
                )
                note = NOTE.format(old=round(old_kcal), basis=basis)
                source_note = row["source_note"] or ""
                if "清炒校库" not in source_note:
                    source_note = f"{source_note} | {note}" if source_note else note
                db.execute(
                    "UPDATE food_catalog SET energy_kcal=?, protein=?, fat=?, carbs=?, "
                    "source_note=? WHERE food_id=?",
                    (kcal, protein, fat, carbs, source_note, fid),
                )
                changed += 1
                print(f"校正 {name}: {old_kcal} -> {kcal} 千卡/100g（{basis}）")
            # 同步 Omni 细账 food_nutrition：主表与细账 per_100g 逐条一致是
            # FoodCatalogReviewMarksTest 的不变量，食物详情也读细账；
            # 只改主表会让详情仍显示虚高原值。整份量按 reference_weight_g 折算，
            # 原虚高值保留在主表 source_note 留痕。
            ent = db.execute(
                "SELECT food_id FROM food_entity WHERE name_cn=?", (name,)
            ).fetchone()
            if ent is not None:
                nut = db.execute(
                    "SELECT reference_weight_g FROM food_nutrition WHERE food_id=?",
                    (ent[0],),
                ).fetchone()
                if nut is not None:
                    ref = nut[0]
                    db.execute(
                        "UPDATE food_nutrition SET energy_kcal_per_100g=?, "
                        "protein_per_100g=?, fat_per_100g=?, carbohydrates_per_100g=?, "
                        "energy_kcal=?, protein_g=?, fat_g=?, carbohydrates_g=?, "
                        "energy_kj_original=? WHERE food_id=?",
                        (
                            kcal, protein, fat, carbs,
                            kcal * ref / 100.0, protein * ref / 100.0,
                            fat * ref / 100.0, carbs * ref / 100.0,
                            kcal * ref / 100.0 * 4.184, ent[0],
                        ),
                    )
        db.commit()
        # 校后自检：纯素清炒不得再有 >180 千卡或脂肪 >12g（C 组含肉蛋豆除外）
        bad = db.execute(
            "SELECT name, energy_kcal, fat FROM food_catalog WHERE name LIKE '清炒%' "
            "AND (energy_kcal > 180 OR fat > 12) "
            "AND name NOT IN ('清炒鹌鹑蛋','清炒包浆豆腐','清炒炸猪皮','清炒豆泡','清炒香干')"
        ).fetchall()
        assert not bad, f"校后仍有纯素清炒异常条目：{[tuple(r) for r in bad]}"
        print(f"完成：校正 {changed} 条，总数仍 {total} 条")
        return 0
    finally:
        db.close()


if __name__ == "__main__":
    raise SystemExit(main())
