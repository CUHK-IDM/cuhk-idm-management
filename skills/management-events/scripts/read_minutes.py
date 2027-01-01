"""Extract local evidence, retaining page or paragraph/table locations. No network."""
import argparse
import json
import sys
import unicodedata
from pathlib import Path

def extract(path, start, end):
    if path.suffix.lower() == ".pdf":
        from pypdf import PdfReader
        doc = PdfReader(path)
        for i in range(start, min(len(doc.pages), end) + 1):
            text = doc.pages[i - 1].extract_text()
            yield f"p{i}", text if text.strip() else "[本页需 OCR 核对]"
    elif path.suffix.lower() == ".docx":
        from docx import Document
        from docx.table import Table
        from docx.text.paragraph import Paragraph
        doc = Document(path)
        for i, element in enumerate(doc.element.body, 1):
            if start <= i <= end:
                if element.tag.endswith("}p"):
                    yield f"段{i}", Paragraph(element, doc).text
                elif element.tag.endswith("}tbl"):
                    for row_id, row in enumerate(Table(element, doc).rows, 1):
                        yield f"表{i}行{row_id}", " | ".join(cell.text for cell in row.cells)
    else:
        raise ValueError("请先将旧版 Word 转换为 DOCX 副本")

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("paths", nargs="+", type=Path)
    ap.add_argument("--start", type=int, default=1)
    ap.add_argument("--end", type=int, default=10**6)
    args = ap.parse_args()
    if not 1 <= args.start <= args.end:
        ap.error("请核对范围")
    files = set()
    for root in args.paths:
        if not root.exists():
            ap.error("文件或目录不存在")
        for path in root.rglob("*") if root.is_dir() else [root]:
            if (path.is_file() and not path.name.startswith("~$") and
                    path.suffix.lower() in (".pdf", ".doc", ".docx") and
                    (root.is_file() or root.resolve() in path.resolve().parents)):
                files.add(path.resolve())
    if not files:
        ap.error("没有找到 PDF 或 Word")
    sys.stdout.reconfigure(encoding="utf-8")
    failed = False
    for path in sorted(files):
        try:
            for anchor, text in extract(path, args.start, args.end):
                if text.strip():
                    print(json.dumps([str(path), anchor, unicodedata.normalize("NFKC",text)], ensure_ascii=False))
        except Exception as exc:
            failed = True
            print("未读取",path.name,type(exc).__name__,str(exc)[:100],file=sys.stderr)
    return int(failed)

if __name__ == "__main__":
    raise SystemExit(main())
