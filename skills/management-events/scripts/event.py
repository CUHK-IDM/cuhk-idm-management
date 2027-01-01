"""Prepare only reviewed summaries. The logged-in Management page handles all remote operations."""
import argparse
import datetime as dt
import hashlib
import json
import re
import sys
import unicodedata
from pathlib import Path

def require(ok, why):
    if not ok:
        raise SystemExit(why)

def payload(row):
    required = {"name","eventType","date","summary","originalTitle"}
    require(isinstance(row,dict) and required <= row.keys() <= required | {"notes"}, "请核对事件字段")
    require(all(isinstance(v,str) and v.strip() for v in row.values()), "字段使用非空字符串")
    result = {k:v.strip() for k,v in row.items()}
    require(result["eventType"] in ("MEETING","TRAINING","REVIEW"), "类型无效")
    try:
        date = dt.date.fromisoformat(result["date"])
        require(date.isoformat()==result["date"] and 1000<=date.year and
                date<=dt.datetime.now(dt.timezone(dt.timedelta(hours=8))).date(), "必须是已发生日期")
    except ValueError:
        raise SystemExit("日期格式为 YYYY-MM-DD")
    for k,n in (("name",100),("summary",200)):
        require(len(result[k].splitlines())==1 and len(result[k].encode('utf-16-le'))<=2*n, "标题或概览格式不正确")
    require(len((result["summary"]+("\n"+result["notes"] if "notes" in result else "")).encode('utf-16-le'))<=4000,
            "事件内容过长")
    title = " ".join(unicodedata.normalize("NFKC",result.pop("originalTitle")).split())
    identity = "|".join([result["date"],result["eventType"],title])
    result["sourceKey"] = hashlib.sha256(identity.encode()).hexdigest()
    return result

def run():
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser(description="本地检查纪要，供已登录的会议录入页使用。不联网。")
    ap.add_argument("inputs", type=Path, nargs="+", help="每场一份已整理的 JSON")
    ap.add_argument("--output", type=Path, help="生成只含精炼内容的批量录入文件")
    args = ap.parse_args()
    require(1 <= len(args.inputs) <= 50, "每批最多 50 场")
    rows = [payload(json.loads(p.read_text(encoding="utf-8-sig"))) for p in args.inputs]
    require(len({r["sourceKey"] for r in rows}) == len(rows), "同一场会议存在多份材料，请先合并")
    require(len({(r["date"], r["name"]) for r in rows}) == len(rows), "请核对同日同名的会议")
    if args.output:
        require(args.output.suffix.lower() == ".json", "录入文件请使用 .json 后缀")
        with args.output.open("x", encoding="utf-8") as target:
            json.dump(rows, target, ensure_ascii=False, indent=2)
        return {"status":"LOCAL_ONLY", "count":len(rows)}
    return {"status":"LOCAL_ONLY", **rows[0]} if len(rows)==1 else rows


if __name__ == "__main__":
    try:
        print(json.dumps(run(), ensure_ascii=False))
    except FileExistsError:
        raise SystemExit("目标文件已存在，请指定新文件名。")
    except (ValueError, OSError, KeyError) as exc:
        raise SystemExit(f"请核对本地文件和内容（{type(exc).__name__}）")
