#!/usr/bin/env python3
"""把 food_name_en.tsv 的英文名灌进资产库 food_catalog.db（Room v6）。

用法（在仓库根目录）：
  python3 tools/food_import/apply_food_name_en.py \
      --db app/src/main/assets/database/food_catalog.db \
      --schema app/schemas/com.qingji.app.data.local.FoodCatalogDatabase/6.json

做四件事，缺一不可：
  1. food_catalog 没有 name_en 列就 ALTER TABLE 加列（TEXT NOT NULL DEFAULT ''），
     与 Room MIGRATION_5_6 的 SQL 完全一致；
  2. 按 food_id 逐条写 name_en，写完校验全量覆盖（2026-12-26 去重后 1249 条）、无空值、无多余 id；
  3. room_master_table 的 identity_hash 换成 6.json 的（KSP 编译生成，不要手算）；
  4. PRAGMA user_version 设为 6。
同时必须把 FoodCatalogDatabase.CATALOG_VERSION 改掉，手机才会删旧库拷新库。
"""
import argparse
import json
import sqlite3
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent


def load_translations(path: Path) -> dict[int, str]:
    out: dict[int, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        food_id, _name, name_en, _source = line.split("\t")
        assert name_en.strip(), f"{food_id} 英文名为空"
        out[int(food_id)] = name_en.strip()
    return out


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--db", required=True)
    ap.add_argument("--schema", required=True, help="KSP 生成的 FoodCatalogDatabase 6.json")
    ap.add_argument("--tsv", default=str(HERE / "food_name_en.tsv"))
    args = ap.parse_args()

    schema = json.loads(Path(args.schema).read_text(encoding="utf-8"))
    version = schema["database"]["version"]
    identity_hash = schema["database"]["identityHash"]
    assert version == 6, f"schema 版本应为 6，实际 {version}"

    translations = load_translations(Path(args.tsv))
    db = sqlite3.connect(args.db)
    try:
        columns = [r[1] for r in db.execute("PRAGMA table_info(food_catalog)")]
        if "name_en" not in columns:
            db.execute("ALTER TABLE `food_catalog` ADD COLUMN `name_en` TEXT NOT NULL DEFAULT ''")
        ids = {r[0] for r in db.execute("SELECT food_id FROM food_catalog")}
        missing = ids - translations.keys()
        extra = translations.keys() - ids
        assert not missing, f"缺翻译 {sorted(missing)[:10]} 共 {len(missing)} 条"
        assert not extra, f"翻译表多余 id {sorted(extra)[:10]} 共 {len(extra)} 条"
        db.executemany(
            "UPDATE food_catalog SET name_en = ? WHERE food_id = ?",
            [(en, fid) for fid, en in translations.items()],
        )
        empty = db.execute(
            "SELECT COUNT(*) FROM food_catalog WHERE name_en = ''"
        ).fetchone()[0]
        assert empty == 0, f"仍有 {empty} 条 name_en 为空"
        db.execute(
            "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, ?)",
            (identity_hash,),
        )
        db.execute(f"PRAGMA user_version = {version}")
        db.commit()
        total = db.execute("SELECT COUNT(*) FROM food_catalog").fetchone()[0]
        print(f"food_catalog {total} 条，name_en 全覆盖，user_version={version}")
        print("identityHash:", identity_hash)
    finally:
        db.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
