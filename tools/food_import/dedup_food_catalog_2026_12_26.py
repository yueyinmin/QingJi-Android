#!/usr/bin/env python3
"""轻记食物库去重（2026-12-26，mulin 已确认逐组清单）。

清单来源：~/workspace/your_files/qingji-food-library-dedup-list-2026-12-26.md
（仓库外确认件；本脚本内嵌逐组结论，执行前逐条与库内核对，对不上直接报错不写库）。

做五件事：
  1. 删 16 条真重复（同名同数值，保留通用/先行条）；
  2. 数值接近的 16 组 OmniFood8K 同名条合并删除，溯源追加进主条 source_note
     （food_entity/food_nutrition 166 条细账保留作溯源档案，不随主表删）；
  3. 45 条品牌条改名加品牌前缀（name 与 name_en 同步，拼音保留菜名部分——
     搜索是拼音前缀匹配，前置品牌拼音会断掉按菜名搜）；
  4. 删 18 处撞正名的别名（清单三 22-39；1-21 变体指主名保留）；
  5. 溯源三表 dishFoodId 改指：200093→200092（同品牌同菜保留条）；
     200155/200166/200245 的保留条是通用条，老乡鸡溯源不挂到通用食物上，
     dishFoodId 置空（与既有「未入库的菜为空串」约定一致，溯源记录本身保留）。
同步 food_name_en.tsv（删行/改名），与资产库保持一对一。

整份口径疑似的 18 组 + 主条本身是 OmniFood 整份量级的西红柿炒鸡蛋/青椒炒鸡蛋
本批不删不改数值，待逐条校每 100g 后再处理。

用法（仓库根目录）：python3 tools/food_import/dedup_food_catalog_2026_12_26.py
同时必须把 FoodCatalogDatabase.CATALOG_VERSION 改掉，手机才会删旧库拷新库。
"""
import sqlite3
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DB = ROOT / "app/src/main/assets/database/food_catalog.db"
TSV = Path(__file__).resolve().parent / "food_name_en.tsv"

# (名称, 保留 id, 删除 id)
TRUE_DUP = [('农家小炒肉（玉耳版本）', 200090, 200091), ('农家小炒肉（鸡蛋干版本）', 200092, 200093), ('口水鸡', 100255, 200034), ('杂粮饭', 100003, 200007), ('清炒油麦菜', 100113, 200112), ('清炒西兰花', 100108, 200115), ('番茄鸡蛋面', 100071, 200012), ('白切鸡', 100254, 200245), ('粉蒸肉', 100227, 200249), ('红烧冬瓜', 100145, 200166), ('红烧鱼块', 100271, 200167), ('胡萝卜炒肉丝', 100214, 200126), ('饭团', 100020, 200072), ('馒头', 100041, 200073), ('香菇青菜', 100140, 200155), ('鱼香肉丝盖饭', 100627, 200157)]
# (名称, 主条 id, 合并删除的 OmniFood id)
MERGES = [('凉拌黄瓜', 100158, 100673), ('山竹', 100437, 100816), ('无花果', 100441, 100804), ('李子', 100429, 100796), ('橘子', 100413, 100812), ('橙子', 100412, 100813), ('油桃', 100428, 100810), ('火龙果', 100422, 100802), ('猕猴桃', 100420, 100806), ('皮蛋', 100359, 100744), ('苹果', 100407, 100799), ('荔枝', 100434, 100819), ('葡萄', 100416, 100811), ('蓝莓', 100425, 100814), ('西瓜', 100418, 100805), ('香蕉', 100411, 100801)]
# (food_id, 新名)
RENAMES = [(200235, '老乡鸡·剁椒鱼头'), (200041, '老乡鸡·卤鸡爪'), (200042, '老乡鸡·卤鸡腿'), (210074, '华莱士·可乐'), (210124, '必胜客·可乐'), (210013, '肯德基·土豆泥'), (200097, '老乡鸡·宫保鸡丁'), (200161, '老乡鸡·小鸡炖蘑菇'), (210026, '麦当劳·巨无霸'), (210122, '必胜客·提拉米苏'), (210076, '华莱士·柠檬水'), (200241, '老乡鸡·梅菜扣肉'), (200053, '老乡鸡·水煮蛋'), (210073, '华莱士·洋葱圈'), (210121, '必胜客·洋葱圈'), (210016, '肯德基·甜筒'), (210004, '肯德基·田园脆鸡堡'), (210062, '华莱士·田园脆鸡堡'), (200058, '老乡鸡·皮蛋瘦肉粥'), (200016, '老乡鸡·米饭'), (200121, '老乡鸡·糖醋排骨'), (200122, '老乡鸡·红烧茄子'), (200064, '老乡鸡·花卷'), (200130, '老乡鸡·芹菜炒香干'), (200065, '老乡鸡·茶叶蛋'), (200260, '老乡鸡·蒜蓉粉丝虾'), (200261, '老乡鸡·蒸南瓜'), (200187, '老乡鸡·薯条'), (210012, '肯德基·薯条'), (210072, '华莱士·薯条'), (210043, '麦当劳·薯条（中份）'), (210014, '肯德基·蛋挞'), (200143, '老乡鸡·西红柿炒鸡蛋'), (200148, '老乡鸡·酸辣土豆丝'), (200024, '老乡鸡·阳春面'), (200153, '老乡鸡·青椒炒鸡蛋'), (210008, '肯德基·香辣鸡翅'), (210068, '华莱士·香辣鸡翅'), (210092, '塔斯汀·香辣鸡翅'), (210001, '肯德基·香辣鸡腿堡'), (210055, '华莱士·香辣鸡腿堡'), (200156, '老乡鸡·鱼香肉丝'), (210071, '华莱士·鸡米花'), (210120, '必胜客·鸡米花'), (200173, '老乡鸡·麻婆豆腐')]
# (food_id, 要删的别名)
ALIAS_DELETIONS = [(210006, '鸡肉卷'), (210009, '奥尔良烤翅'), (210009, '奥尔良鸡翅'), (210011, '鸡米花'), (210012, '炸薯条'), (210015, '蛋挞'), (210017, '圣代'), (210018, '圣代'), (210061, '鸡肉卷'), (210067, '炸鸡腿'), (210072, '炸薯条'), (210077, '香辣鸡腿堡'), (210089, '奥尔良鸡翅'), (210090, '薯条'), (210093, '上校鸡块'), (210094, '鸡米花'), (210100, '无糖可乐'), (210106, '肉酱意面')]
# 溯源 dishFoodId 改指（删除 id -> 保留 id）；置空的单独列
TRACE_REMAP = {200093: 200092}
TRACE_CLEAR = [200155, 200166, 200245]

BRAND_EN = {
    "laoxiangji": "Laoxiangji",
    "kfc": "KFC",
    "mcdonalds": "McDonald's",
    "hls": "Wallace",
    "pizzahut": "Pizza Hut",
    "tastien": "Tastien",
}


def main() -> int:
    db = sqlite3.connect(DB)
    db.row_factory = sqlite3.Row
    try:
        total = db.execute("SELECT COUNT(*) FROM food_catalog").fetchone()[0]
        if total == 1249:
            print("已是去重后 1249 条，跳过（幂等）")
            return 0
        assert total == 1281, f"去重前应为 1281 条，实际 {total}"

        def row(fid):
            r = db.execute("SELECT * FROM food_catalog WHERE food_id=?", (fid,)).fetchone()
            assert r is not None, f"food_id {fid} 不存在"
            return r

        # ---- 执行前逐条核对清单与库一致 ----
        for name, keep, dele in TRUE_DUP:
            k, x = row(keep), row(dele)
            assert k["name"] == name and x["name"] == name, (name, k["name"], x["name"])
            assert (k["energy_kcal"], k["protein"], k["fat"], k["carbs"]) == (
                x["energy_kcal"], x["protein"], x["fat"], x["carbs"]), f"{name} 数值不一致，不是真重复"
        for name, main_id, omni_id in MERGES:
            m, o = row(main_id), row(omni_id)
            assert m["name"] == name and o["name"] == name
            assert o["source_id"] == "OmniFood8K", (name, o["source_id"])
        for fid, new_name in RENAMES:
            r = row(fid)
            assert new_name.endswith(r["name"]) and "·" in new_name, (fid, r["name"], new_name)
            assert r["source_id"] in BRAND_EN, (fid, r["source_id"])
            assert r["name_en"], f"{fid} name_en 为空"
        for fid, alias in ALIAS_DELETIONS:
            assert alias in row(fid)["aliases"].split("|"), (fid, alias)

        with db:  # 单事务，任一步失败整批回滚
            # 1+2. 合并溯源并入主条后删除
            for name, main_id, omni_id in MERGES:
                note = row(main_id)["source_note"]
                merged = (note + f"；2026-12-26 去重合并 OmniFood8K 同名条"
                          f"（原 food_id {omni_id}，数值接近，细账见 food_entity）")
                db.execute("UPDATE food_catalog SET source_note=? WHERE food_id=?",
                           (merged, main_id))
            delete_ids = [d for _, _, d in TRUE_DUP] + [o for _, _, o in MERGES]
            db.executemany("DELETE FROM food_catalog WHERE food_id=?",
                           [(i,) for i in delete_ids])

            # 3. 品牌前缀改名（中英文同步）
            for fid, new_name in RENAMES:
                r = row(fid)
                new_en = f"{BRAND_EN[r['source_id']]} · {r['name_en']}"
                db.execute("UPDATE food_catalog SET name=?, name_en=? WHERE food_id=?",
                           (new_name, new_en, fid))

            # 4. 删撞名别名
            for fid, alias in ALIAS_DELETIONS:
                parts = [p for p in row(fid)["aliases"].split("|") if p and p != alias]
                db.execute("UPDATE food_catalog SET aliases=? WHERE food_id=?",
                           ("|".join(parts), fid))

            # 5. 溯源三表 dishFoodId 改指/置空
            for table in ("brand_dish_trace", "brand_dish_ingredient",
                          "brand_dish_processing"):
                for old, new in TRACE_REMAP.items():
                    db.execute(f"UPDATE {table} SET dishFoodId=? WHERE dishFoodId=?",
                               (str(new), str(old)))
                for old in TRACE_CLEAR:
                    db.execute(f"UPDATE {table} SET dishFoodId='' WHERE dishFoodId=?",
                               (str(old),))

        # ---- 同步英文名对照表 ----
        rename_map = dict(RENAMES)
        delete_set = set(delete_ids)
        out = []
        for line in TSV.read_text(encoding="utf-8").splitlines():
            if line.startswith("#"):
                out.append(line.replace("1281 条全量", "1249 条全量（2026-12-26 去重后）"))
                continue
            if not line.strip():
                continue
            fid, name, name_en, source = line.split("\t")
            fid = int(fid)
            if fid in delete_set:
                continue
            if fid in rename_map:
                r = row(fid)
                name, name_en = r["name"], r["name_en"]
            out.append(f"{fid}\t{name}\t{name_en}\t{source}")
        TSV.write_text("\n".join(out) + "\n", encoding="utf-8")

        # ---- 执行后校验 ----
        total = db.execute("SELECT COUNT(*) FROM food_catalog").fetchone()[0]
        assert total == 1249, total
        assert db.execute("SELECT COUNT(*) FROM food_catalog WHERE name_en=''").fetchone()[0] == 0
        dup = db.execute(
            "SELECT name, COUNT(*) c FROM food_catalog GROUP BY name HAVING c>1").fetchall()
        print(f"去重完成：1281 -> {total} 条；删 {len(delete_ids)}"
              f"（真重复 {len(TRUE_DUP)} + 合并 {len(MERGES)}）；"
              f"改名 {len(RENAMES)}；删别名 {len(ALIAS_DELETIONS)}")
        print("剩余同名组（整份口径待校，预期 18 组）:", len(dup),
              [r[0] for r in dup])
        for src, cnt in db.execute(
                "SELECT source_id, COUNT(*) FROM food_catalog GROUP BY 1 ORDER BY 1"):
            print(f"  {src}: {cnt}")
        print("audit_status 分布:", db.execute(
            "SELECT audit_status, COUNT(*) FROM food_catalog GROUP BY 1").fetchall()
            and [tuple(r) for r in db.execute(
                "SELECT audit_status, COUNT(*) FROM food_catalog GROUP BY 1")])
    finally:
        db.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
