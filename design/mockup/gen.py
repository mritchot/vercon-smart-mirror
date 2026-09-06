# Generates the round-3 artboards. Run: python3 gen.py
HEAD = """<!doctype html>
<html>
<head>
  <meta charset="utf-8">
  <script src="./support.js"></script>
</head>
<body>
<x-dc>
<helmet>
  <link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=IBM+Plex+Mono:wght@200;300;400;500&family=M+PLUS+1+Code:wght@300;400&display=swap">
  <style>
    body { margin: 0; background: #000000; }
    a { color: #efe9da; } a:hover { color: #c1503c; }
%s  </style>
</helmet>
"""
TAIL = "</x-dc>\n</body>\n</html>\n"

DAY = dict(hi="#efe9da", fg="#d9d2c0", dim="rgba(217,210,192,0.62)", faint="rgba(217,210,192,0.40)", rule="rgba(217,210,192,0.22)", box="rgba(217,210,192,0.55)")
NIGHT = dict(hi="#b5462f", fg="#9a3c29", dim="rgba(181,70,47,0.55)", faint="rgba(181,70,47,0.40)", rule="rgba(181,70,47,0.22)", box="rgba(181,70,47,0.55)")

def root(inner, cls=""):
    c = f' class="{cls}"' if cls else ""
    return (f'<div{c} style="position: relative; width: 1920px; height: 1080px; background: #000000; '
            f"font-family: 'IBM Plex Mono', ui-monospace, monospace; overflow: hidden; box-sizing: border-box;\">\n{inner}</div>\n")

def clock(P, t, size=176, cls=""):
    c = f' class="{cls}"' if cls else ""
    return (f'  <div{c} style="position: absolute; left: 96px; top: 72px; font-size: {size}px; font-weight: 300; line-height: 1; '
            f'letter-spacing: -4px; color: {P["hi"]}; transform-origin: 0px 0px;">{t}</div>\n')

def daterow(P, top, cls=""):
    c = f' class="{cls}"' if cls else ""
    return (f'  <div{c} style="position: absolute; left: 96px; top: {top}px; display: flex; align-items: baseline; gap: 24px;">\n'
            f'    <div style="font-size: 44px; font-weight: 300; line-height: 1; letter-spacing: 2px; color: {P["fg"]};">2026.09.06</div>\n'
            f'    <div style="font-size: 22px; letter-spacing: 7px; color: {P["dim"]};">SUN</div>\n  </div>\n')

def rule(P, top, cls=""):
    c = f' class="{cls}"' if cls else ""
    return f'  <div{c} style="position: absolute; left: 96px; top: {top}px; width: 620px; height: 1px; background: {P["rule"]};"></div>\n'

def weather(P, top, temp, cond, cls=""):
    c = f' class="{cls}"' if cls else ""
    return (f'  <div{c} style="position: absolute; left: 96px; top: {top}px; display: flex; align-items: center; gap: 32px;">\n'
            f'    <div style="font-size: 96px; font-weight: 300; line-height: 1; letter-spacing: -2px; color: {P["hi"]};">{temp}</div>\n'
            f'    <div style="display: flex; flex-direction: column; gap: 10px;">\n'
            f'      <div style="font-size: 26px; letter-spacing: 5px; color: {P["fg"]};">{cond}</div>\n'
            f'      <div style="font-size: 22px; letter-spacing: 5px; color: {P["dim"]}; white-space: nowrap;">H 33° / L 26° · SINGAPORE</div>\n'
            f'    </div>\n  </div>\n')

def row(P, time, title, tag, next_=False, width=684, tsize=30, timew=100, marker=True):
    mk = ""
    if marker:
        bg = f"background: {P['hi']}; transform: rotate(45deg); " if next_ else ""
        mk = f'      <div style="width: 12px; height: 12px; {bg}flex: none;"></div>\n'
    col = P["hi"] if next_ else P["fg"]
    return (f'    <div style="display: flex; align-items: center; gap: 20px; width: {width}px;">\n{mk}'
            f'      <div style="width: {timew}px; flex: none; font-size: {tsize-4}px; letter-spacing: 2px; color: {P["dim"]};">{time}</div>\n'
            f'      <div style="flex: 1 1 0px; min-width: 0px; font-size: {tsize}px; letter-spacing: 1px; color: {col}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;">{title}</div>\n'
            f'      <div style="flex: none; font-size: 18px; letter-spacing: 5px; color: {P["faint"]};">{tag}</div>\n    </div>\n')

def label(P, text, mt=0, size=22):
    m = f" margin-top: {mt}px;" if mt else ""
    return f'    <div style="font-size: {size}px; letter-spacing: 6px; color: {P["dim"]}; margin-bottom: 6px;{m}">{text}</div>\n'

def agenda_block(P, top, sections, hint=True, cls="", more=0):
    c = f' class="{cls}"' if cls else ""
    out = f'  <div{c} style="position: absolute; left: 96px; top: {top}px; display: flex; flex-direction: column; gap: 12px;">\n'
    first = True
    for name, rows in sections:
        out += label(P, name, 0 if first else 20); first = False
        for r in rows: out += row(P, *r)
    if more:
        out += f'    <div style="margin-left: 152px; font-size: 22px; letter-spacing: 5px; color: {P["faint"]};">+{more} MORE · 14日</div>\n'
    if hint:
        out += f'    <div style="font-size: 20px; letter-spacing: 6px; color: {P["faint"]}; margin-top: 22px;">14日 · TAP FOR 14 DAYS</div>\n'
    return out + "  </div>\n"

def greeting(P, kana, sub, cls=""):
    c = f' class="{cls}"' if cls else ""
    return (f'  <div{c} style="position: absolute; left: 800px; top: 72px; display: flex; gap: 16px;">\n'
            f"    <div style=\"font-family: 'M PLUS 1 Code', 'IBM Plex Mono', monospace; font-weight: 300; font-size: 60px; line-height: 1; letter-spacing: 10px; color: {P['hi']}; writing-mode: vertical-rl; text-orientation: upright;\">{kana}</div>\n"
            f'    <div style="font-size: 20px; letter-spacing: 6px; color: {P["dim"]}; writing-mode: vertical-rl; text-orientation: mixed; padding-top: 4px;">{sub}</div>\n  </div>\n')

TODAY = ("今日 · TODAY", [("19:30", "Dinner · Tiong Bahru", "PERSONAL", True), ("21:00", "Call with Montreal", "WORK")])
TOMORROW = ("明日 · TOMORROW", [("08:30", "Gym", "PERSONAL"), ("10:00", "Sprint planning", "WORK"), ("13:00", "Dentist · Novena", "PERSONAL")])
NIGHT_SECTIONS = [("明日 · TOMORROW", [("08:30", "Gym", "PERSONAL", True), ("10:00", "Sprint planning", "WORK"), ("13:00", "Dentist · Novena", "PERSONAL")]),
                  ("火 · TUE 09.08", [("19:00", "Climbing", "PERSONAL")])]

def column_view(P, t, temp, cond, sections, kana, sub, cls=None, more=0):
    k = (lambda n: n) if cls else (lambda n: "")
    return (clock(P, t, cls=k("a-clock")) + daterow(P, 264, cls=k("a-out")) + rule(P, 348, cls=k("a-out")) +
            weather(P, 384, temp, cond, cls=k("a-out")) + rule(P, 520, cls=k("a-out")) +
            agenda_block(P, 556, sections, cls=k("a-out"), more=more) + greeting(P, kana, sub, cls=k("a-out")))

# ---- 14-day end state ----
WEEK1 = [("月 · MON 09.07", [("08:30", "Gym", "PERSONAL"), ("10:00", "Sprint planning", "WORK"), ("13:00", "Dentist · Novena", "PERSONAL")]),
         ("火 · TUE 09.08", [("19:00", "Climbing", "PERSONAL")]),
         ("水 · WED 09.09", [("14:00", "Design review", "WORK")]),
         ("木 · THU 09.10", [("12:30", "Lunch · Katong", "PERSONAL")]),
         ("金 · FRI 09.11", [("16:00", "Quarterly review", "WORK"), ("18:30", "Drinks · Duxton", "PERSONAL")]),
         ("土 · SAT 09.12", [("10:00", "Market · Tekka", "PERSONAL")]),
         ("日 · SUN 09.13", [("16:00", "Football", "PERSONAL")])]
WEEK2 = [("月 · MON 09.14", [("07:00", "Flight · Changi T3", "PERSONAL")]),
         ("火 · TUE 09.15", []),
         ("水 · WED 09.16", [("11:00", "Team lunch", "WORK"), ("19:30", "Dinner", "PERSONAL")]),
         ("木 · THU 09.17", []),
         ("金 · FRI 09.18", [("20:00", "Concert · Esplanade", "PERSONAL")]),
         ("土 · SAT 09.19", [("09:00", "Hike · MacRitchie", "PERSONAL")]),
         ("日 · SUN 09.20", [("11:00", "Brunch", "PERSONAL")])]

def dayblock(P, name, rows):
    out = f'      <div style="display: flex; flex-direction: column; gap: 8px;">\n        <div style="font-size: 22px; letter-spacing: 6px; color: {P["dim"]};">{name}</div>\n'
    if not rows:
        out += f'        <div style="font-size: 26px; letter-spacing: 2px; color: rgba(217,210,192,0.30);">—</div>\n'
    for r in rows:
        out += "    " + row(P, r[0], r[1], r[2], width=816, tsize=28, timew=96, marker=False).replace("\n", "\n    ").rstrip(" ")
    return out + "      </div>\n"

def chip(P, text, on):
    if on:
        return (f'      <div style="display: flex; align-items: center; gap: 14px; height: 52px; padding: 0px 22px; border: 1px solid {P["box"]}; box-sizing: border-box;">\n'
                f'        <div style="width: 12px; height: 12px; background: {P["hi"]}; transform: rotate(45deg); flex: none;"></div>\n'
                f'        <div style="font-size: 22px; letter-spacing: 6px; color: {P["hi"]};">{text}</div>\n      </div>\n')
    return (f'      <div style="display: flex; align-items: center; height: 52px; padding: 0px 22px; border: 1px solid {P["rule"]}; box-sizing: border-box;">\n'
            f'        <div style="font-size: 22px; letter-spacing: 6px; color: {P["dim"]};">{text}</div>\n      </div>\n')

def agenda_view(P, cls=None, with_clock=True):
    k = (lambda n: n) if cls else (lambda n: "")
    c1 = f' class="{k("g-in")}"' if cls else ""
    out = ""
    if with_clock:
        out += f'  <div style="position: absolute; left: 96px; top: 64px; font-size: 64px; font-weight: 300; line-height: 1; letter-spacing: -1px; color: {P["hi"]};">19:42</div>\n'
    out += (f'  <div{c1} style="position: absolute; left: 320px; top: 76px; display: flex; align-items: baseline; gap: 24px;">\n'
            f'    <div style="font-size: 24px; letter-spacing: 6px; color: {P["dim"]};">2026.09.06 SUN</div>\n'
            f'    <div style="font-size: 22px; letter-spacing: 6px; color: {P["faint"]};">14日 · NEXT 14 DAYS</div>\n  </div>\n')
    out += (f'  <div{c1} style="position: absolute; right: 96px; top: 64px; display: flex; flex-direction: column; align-items: flex-end; gap: 12px;">\n'
            f'    <div style="display: flex; align-items: center; gap: 12px;">\n'
            + chip(P, "ALL", True) + chip(P, "PERSONAL", False) + chip(P, "WORK", False) +
            f'    </div>\n'
            f'    <div style="font-size: 20px; letter-spacing: 5px; color: {P["faint"]};">AUTO · PERSONAL AFTER 19:00 + WEEKENDS</div>\n  </div>\n')
    out += f'  <div{c1} style="position: absolute; left: 96px; right: 96px; top: 184px; display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 96px;">\n'
    for week in (WEEK1, WEEK2):
        out += '    <div style="display: flex; flex-direction: column; gap: 22px;">\n'
        for name, rows in week: out += dayblock(P, name, rows)
        out += "    </div>\n"
    out += "  </div>\n"
    out += f'  <div{c1} style="position: absolute; left: 96px; bottom: 56px; font-size: 20px; letter-spacing: 6px; color: {P["faint"]};">SWIPE · 次の2週間 · TAP CLOCK TO RETURN</div>\n'
    return out

ANIM = """    @keyframes a-clock { 0%, 25% { transform: scale(1); } 35%, 70% { transform: scale(0.3636) translate(0px, -22px); } 80%, 100% { transform: scale(1); } }
    @keyframes a-out { 0%, 25% { opacity: 1; transform: translateY(0px); } 35%, 70% { opacity: 0; transform: translateY(-16px); } 80%, 100% { opacity: 1; transform: translateY(0px); } }
    @keyframes g-in { 0%, 30% { opacity: 0; transform: translateY(24px); } 40%, 66% { opacity: 1; transform: translateY(0px); } 76%, 100% { opacity: 0; transform: translateY(24px); } }
    .a-clock { animation: a-clock 8s cubic-bezier(0.4, 0, 0.2, 1) infinite; }
    .a-out { animation: a-out 8s cubic-bezier(0.4, 0, 0.2, 1) infinite; }
    .g-in { animation: g-in 8s cubic-bezier(0.4, 0, 0.2, 1) infinite; }
"""

files = {}
files["Main.dc.html"] = HEAD % "" + root(column_view(DAY, "19:42", "31°", "PARTLY CLOUDY 薄曇", [TODAY, TOMORROW], "こんばんは", "GOOD EVENING · 接続確立", more=2)) + TAIL
files["Night.dc.html"] = HEAD % "" + root(column_view(NIGHT, "23:40", "27°", "CLEAR 晴", NIGHT_SECTIONS, "おやすみ", "GOOD NIGHT · 夜間モード")) + TAIL
idle = (clock(DAY, "19:42") + daterow(DAY, 264) + rule(DAY, 348) + weather(DAY, 384, "31°", "PARTLY CLOUDY 薄曇") + rule(DAY, 520) +
        f'  <div style="position: absolute; left: 96px; bottom: 56px; font-size: 20px; letter-spacing: 6px; color: {DAY["faint"]};">IDLE · 長押しで戻る · LONG-PRESS TO RETURN</div>\n')
files["Idle.dc.html"] = HEAD % "" + root(idle) + TAIL
files["Agenda.dc.html"] = HEAD % "" + root(agenda_view(DAY)) + TAIL
files["Expand.dc.html"] = (HEAD % ANIM + root(column_view(DAY, "19:42", "31°", "PARTLY CLOUDY 薄曇", [TODAY, TOMORROW], "こんばんは", "GOOD EVENING · 接続確立", cls=True)
                           + agenda_view(DAY, cls=True, with_clock=False)) + TAIL)
for n, s in files.items():
    open(n, "w").write(s); print("wrote", n, len(s))
