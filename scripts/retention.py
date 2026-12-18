from pathlib import Path
from datetime import datetime
import sys
archives=sorted(Path(sys.argv[1]).glob('delivery-????????-??????.aes'),reverse=True)
days=set()
weeks=set()
for path in archives:
    try: date=datetime.strptime(path.stem,'delivery-%Y%m%d-%H%M%S').date()
    except ValueError: continue
    week=date.isocalendar()[:2]
    daily=date not in days and len(days)<7
    weekly=week not in weeks and len(weeks)<4
    days.add(date)
    weeks.add(week)
    if not (daily or weekly): path.unlink()
