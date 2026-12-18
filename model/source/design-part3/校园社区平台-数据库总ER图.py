"""从同目录 7 张模块图源生成总 ER 图。运行 python 本文件，仅依赖 Python 3.9+ 标准库。"""
from pathlib import Path
from html import escape
from collections import defaultdict
import re

HERE = Path(__file__).resolve().parent
OUT = HERE.parents[1] / "images" / HERE.name / "校园社区平台-数据库总ER图.svg"
MODS = {
    1: ("访问与账号", "#2154A5"),
    2: ("板块与帖子", "#0D666B"),
    3: ("互动与收藏", "#158070"),
    4: ("社区治理与权限", "#664B93"),
    5: ("私信", "#A34B38"),
    6: ("站内通知", "#926010"),
    7: ("跑腿任务", "#315778"),
    8: ("虚拟宠物", "#477038"),
}
# 表名以模块图为准，重复出现的 M1 账号引用只展开一次。
tables = {}


def register(name, mod, rows):
    name = "".join(w.title() for w in name.split("_")) if name.isupper() else name
    if name == "UserAccount" and (mod != 1 or name in tables):
        return
    assert name not in tables and rows, name
    tables[name] = (mod, dict(rows))


for f in sorted(HERE.glob("M*-数据库ER图.mmd")):
    text = f.read_text(encoding="utf-8-sig")
    for name, block in re.findall(r"^    (\w+) \{\n(.*?)^    \}", text, re.M | re.S):
        fields = []
        for line in block.strip().splitlines():
            _, col, *tags = line.split('"')[0].split()
            fields.append((col, "".join(tags).replace(",", " ")))
        register(name, int(f.name[1]), fields)

dot = (HERE / "M2_M3-数据库ER图.dot").read_text(encoding="utf-8")
for name, mod, block in re.findall(r'(\w+) \[label="\{\w+ · M(\d)\|(.+?)\}"', dot):
    fields = []
    for part in block.split("\\l"):
        if part and not part.startswith("UK "):
            fields.append((part.split()[0], " ".join(re.findall("[PFU]K", part))))
    register(name, int(mod), fields)

# 一行一个表，列号、顶端坐标、中文名。
layout = {
    "Board": (0, 202, "话题板块"),
    "Post": (0, 434, "帖子"),
    "PostLike": (1, 202, "点赞"),
    "Favorite": (1, 393, "收藏"),
    "Comment": (1, 585, "评论"),
    "Report": (2, 202, "举报"),
    "AdminAuditLog": (2, 615, "管理审计日志"),
    "UserRestriction": (3, 202, "账号限制"),
    "Permission": (4, 202, "权限"),
    "RolePermission": (4, 392, "角色权限"),
    "Role": (4, 565, "角色"),
    "UserRole": (4, 738, "用户角色"),
    "AuthSession": (5, 202, "登录会话"),
    "UserAccount": (5, 545, "用户账号"),
    "EmailVerificationChallenge": (6, 202, "邮箱验证码"),
    "ErrandTask": (0, 1072, "跑腿任务"),
    "CancellationRequest": (1, 1072, "取消申请"),
    "TaskDispute": (1, 1476, "任务纠纷"),
    "DisputeHandlingRecord": (2, 1072, "纠纷处理结果"),
    "DisputeMessage": (2, 1476, "纠纷发言"),
    "ContactRequest": (3, 1072, "联系申请"),
    "ContactRelationship": (3, 1370, "联系关系"),
    "Notification": (4, 1072, "站内通知"),
    "PrivateMessage": (4, 1476, "私信消息"),
    "Pet": (5, 1072, "虚拟宠物"),
    "CheckInRecord": (5, 1370, "签到记录"),
    "GrowthRule": (6, 1072, "成长规则"),
    "GrowthStage": (6, 1370, "成长阶段"),
}
assert layout.keys() == tables.keys(), set(layout) ^ set(tables)
# 同表内的 U 标记共同构成一个联合唯一键。单列唯一键仍标 UK。
unique = {
    "Post": ["author_id", "idempotency_key"],
    "ContactRelationship": ["user_a_id", "user_b_id"],
    "Notification": ["user_id", "type", "event_id"],
    "ErrandTask": ["publisher_id", "request_key"],
    "GrowthStage": ["rule_version", "minimum_growth"],
    "CheckInRecord": ["pet_id", "business_date"],
}
# 下列为非账号外键。其余 FK 均引用 UserAccount.id。
links = {
    ("Post", "board_id"): "Board",
    ("PostLike", "post_id"): "Post",
    ("Favorite", "post_id"): "Post",
    ("Comment", "post_id"): "Post",
    ("UserRole", "role_id"): "Role",
    ("RolePermission", "role_id"): "Role",
    ("RolePermission", "permission_id"): "Permission",
    ("PrivateMessage", "contact_id"): "ContactRelationship",
    ("CancellationRequest", "task_id"): "ErrandTask",
    ("TaskDispute", "task_id"): "ErrandTask",
    ("DisputeMessage", "dispute_id"): "TaskDispute",
    ("DisputeHandlingRecord", "dispute_id"): "TaskDispute",
    ("Pet", "rule_version"): "GrowthRule",
    ("CheckInRecord", "rule_version"): "GrowthRule",
    ("GrowthStage", "rule_version"): "GrowthRule",
    ("CheckInRecord", "pet_id"): "Pet",
}
optional = {"removed_by", "revoked_by", "terminated_by", "acceptor_id", "closed_by"}
all_fk = {(t, f) for t, (_, rows) in tables.items() for f, k in rows.items() if "FK" in k}
account_fk = all_fk - links.keys()
assert set(links) <= all_fk and all(f.endswith(("_id", "_by")) for _, f in account_fk)
assert all(set(cols) <= tables[t][1].keys() for t, cols in unique.items())
W, H, CW, STEP = 2960, 1804, 320, 24
BG, INK, SOFT, BLUE, LINE = "#F3F6FA", "#142D44", "#4A6076", "#326BC0", "#284C61"
art = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}" role="img" aria-labelledby="title desc">',
       '<title id="title">校园社区平台 · 数据库总 ER 图</title>',
       '<desc id="desc">八个模块共二十八张表。蓝线通向同一账号主键，深色线连接其他外键，虚线框说明多态逻辑引用。</desc>',
       '<style>text{font-family:"Microsoft YaHei","PingFang SC","Noto Sans CJK SC",sans-serif}.code{font-family:Consolas,"Liberation Mono",monospace}</style>']


def rect(x, y, w, h, fill, r=0, stroke="none", dash=""):
    art.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{r}" fill="{fill}" stroke="{stroke}" stroke-width="1.6" {dash}/>')


def label(x, y, s, size=17, color=INK, weight=400, anchor="start", mono=False):
    cls = ' class="code"' if mono else ""
    art.append(f'<text x="{x}" y="{y}" font-size="{size}" fill="{color}" font-weight="{weight}" text-anchor="{anchor}"{cls}>{escape(s)}</text>')


def path(points, color, width=2.2):
    art.append(f'<polyline points="{" ".join(f"{x},{y}" for x,y in points)}" stroke="{color}" stroke-width="{width}" stroke-linecap="round" stroke-linejoin="round" fill="none"/>')


def dot_at(x, y, r=4, color=BLUE, hollow=False):
    art.append(f'<circle cx="{x}" cy="{y}" r="{r}" fill="{BG if hollow else color}" stroke="{color}" stroke-width="2"/>')


def pos(t, f=None, side=0):
    col, y, _ = layout[t]
    return 90 + col*410 + CW*side, y if f is None else y+78+STEP*list(tables[t][1]).index(f)


def box(t):
    x,y=pos(t)
    return x,y,CW,72+len(tables[t][1])*STEP


rect(0, 0, W, H, BG)
rect(0, 0, W, 157, "#10293E")
label(88, 66, "校园社区平台  /  数据库总 ER 图", 39, "#FFFFFF", 700)
label(W-90, 61, f"08  模块     /     {len(tables)}  数据表     /     {len(all_fk)}  外键", 23, "#CBE1F1", 600, "end")
for i,(m,(name,c)) in enumerate(MODS.items()):
    x=90+352*i
    rect(x, 96, 52, 34, c, 6)
    label(x+26,120,f"M{m}",20,"white",700,"middle",True)
    label(x+66,120,name,20,"#E6F0F7",600)

# 两侧短线表示一，叉线表示多；圆圈表示最小基数为零。
def tick(x,y,c):
    path([(x,y-8),(x,y+8)],c,2)


def child(x,y,d,c,one=False,minimum=0):
    if one:
        tick(x+d*8,y,c)
    else:
        path([(x,y-8),(x+d*14,y),(x,y+8)],c,2)
    if minimum:
        tick(x+d*22,y,c)
    else:
        dot_at(x+d*22,y,4.5,c,True)


def link(t,f,side,other,bend):
    parent=links[t,f]
    x,y=pos(t,f,side)
    pk=next(iter(tables[parent][1]))
    u,v=pos(parent,pk,other)
    sign=2*side-1
    q=2*other-1
    assert (bend-x)*sign>=29 and (bend-u)*q>=17
    art.append(f'<g><title>{t}.{f} → {parent}.{pk}</title>')
    points=[(u,v),(bend,v),(bend,y),(x,y)]
    path(points,BG,7)
    path(points,LINE)
    tick(u+q*7,v,LINE)
    tick(u+q*14,v,LINE)
    child(x,y,sign,LINE,t=="DisputeHandlingRecord",t in {"GrowthStage","DisputeMessage"})
    art.append('</g>')
    drawn.add((t,f))


drawn=set()
BUS=993
rect(44,BUS-38,W-88,76,"#E4EDF9",15)
path([(49,BUS),(2550,BUS)],BLUE,3.6)
label(2580,BUS+7,"UserAccount.id",22,BLUE,700,mono=True)
# 账号主键和各角色外键共用一条主干，避免在全图重复绘制账号表。
rails = {
    "Post": (0,49), "PostLike": (1,858), "Favorite": (1,858), "Comment": (1,858),
    "Report": (0,883), "AdminAuditLog": (0,883), "UserRestriction": (0,1282),
    "UserRole": (1,2090), "AuthSession": (1,2497),
    "ErrandTask": (0,49), "CancellationRequest": (1,851), "TaskDispute": (1,851),
    "DisputeHandlingRecord": (1,1262), "DisputeMessage": (1,1262),
    "ContactRequest": (0,1292), "ContactRelationship": (0,1292),
    "Notification": (1,2090), "PrivateMessage": (1,2090), "Pet": (0,2100)
}
branches=defaultdict(list)
for t,f in sorted(account_fk):
    side,b=rails[t]
    x,y=pos(t,f,side)
    branches[b].append((t,f,x,y,side))
for b,ports in branches.items():
    ys=[p[3] for p in ports]+[BUS]
    path([(b,min(ys)),(b,max(ys))],BLUE)
    dot_at(b,BUS)
    for t,f,x,y,side in ports:
        art.append(f'<g><title>{t}.{f} → UserAccount.id</title>')
        path([(b,y),(x,y)],BLUE)
        if min(ys)<y<max(ys):
            dot_at(b,y,2.6)
        child(x,y,2*side-1,BLUE,t=="Pet")
        art.append("</g>")
        drawn.add((t,f))
x,y=pos("UserAccount","id",1)
path([(x,y),(2497,y)],BLUE,3.6)
tick(x+7,y,BLUE)
tick(x+14,y,BLUE)
dot_at(2497,y)

link("Post","board_id",0,0,49)
for t in ["PostLike","Favorite","Comment"]:
    link(t,"post_id",0,1,451)
link("RolePermission","permission_id",0,0,1683)
link("RolePermission","role_id",1,1,2090)
link("UserRole","role_id",0,0,1683)
for t in ["CancellationRequest","TaskDispute"]:
    link(t,"task_id",0,1,451)
for t in ["DisputeHandlingRecord","DisputeMessage"]:
    link(t,"dispute_id",0,1,875)
link("PrivateMessage","contact_id",0,1,1690)
for t in ["Pet","CheckInRecord"]:
    link(t,"rule_version",1,0,2505)
link("CheckInRecord","pet_id",0,0,2110)
link("GrowthStage","rule_version",1,1,2910)
assert drawn==all_fk

for t,(col,top,cn) in layout.items():
    x,y,w,h=box(t)
    mod,rows=tables[t]
    color=MODS[mod][1]
    assert y+h <= (935 if y<BUS else 1700), (t,y+h)
    for other,(c,b,_) in layout.items():
        assert c!=col or b<=y or b>=y+h+14, (t,other,y+h,b)
    art.append(f'<g id="{t}"><title>{cn} · {t}</title>')
    rect(x,y+4,w,h,"#DFE6EE",10)
    rect(x,y,w,h,"white",10,BLUE if t=="UserAccount" else "#C4D2DE")
    rect(x,y,w,60,color,10)
    rect(x,y+40,w,20,color)
    label(x+14,y+25,cn,20,"white",700)
    label(x+w-14,y+25,f"M{mod}",18,"white",700,"end",True)
    label(x+14,y+49,t,18,"white",600,mono=True)
    for i,(f,k) in enumerate(rows.items()):
        _,v=pos(t,f)
        if i%2:
            rect(x+2,v-12,w-4,24,"#F3F7FA")
        if f in optional or (t,f)==("Report","operator_id"):
            k=k.replace("FK","FK?")
        if f in unique.get(t,[]):
            k=(k+" U").strip()
        if f=="target_id":
            k="REF"
        label(x+14,v+6,f,17.5,INK,600 if "PK" in k else 400,mono=True)
        if k:
            label(x+w-14,v+5,k,15,BLUE if (t,f) in account_fk else color,700,"end",True)
    art.append("</g>")

rect(1320,576,CW,315,"#F9FBFF",12,"#8F9FBC",'stroke-dasharray="7 6"')
label(1339,610,"多态引用  /  REF",21,INK,700)
label(1339,641,"target_type + target_id",18,MODS[4][1],600,mono=True)
label(1339,669,"由目标类型确定表，无固定外键。",17,SOFT)
for y,name,lines in [
    (708,"举报",["帖子、评论"]),
    (756,"审计",["举报、帖子、评论、账号、","板块、任务纠纷"]),
    (830,"通知",["帖子、联系申请、跑腿任务、","举报、账号限制"]),
]:
    label(1339,y,name,17,INK,700)
    for i,s in enumerate(lines):
        label(1393,y+i*26,s,16,SOFT)

rect(2550,508,CW,383,"white",12,"#C4D2DE")
label(2570,546,"图例",22,INK,700)
for i,(key,desc) in enumerate([("PK","主键，多列时为联合主键"),("UK","单列唯一键"),("U","同表标记列组成联合唯一键"),("FK","外键，FK? 表示可为空")]):
    y=583+i*35
    label(2570,y,key,18,INK,700,mono=True)
    label(2621,y,desc,16.5,SOFT)
path([(2570,720),(2605,720)],BLUE,3)
dot_at(2587,720,3)
label(2621,726,"统一连接用户账号主键",17,BLUE,600)
for i,s in enumerate(["恰好一条","零或一条","零到多条","一到多条"]):
    y=757+i*35
    path([(2570,y),(2605,y)],LINE)
    if i==0:
        tick(2578,y,LINE)
        tick(2592,y,LINE)
    else:
        child(2570,y,1,LINE,i==1,i==3)
    label(2621,y+6,s,17,SOFT)

path([(90,1712),(2870,1712)],"#B9C9D9",1.6)
label(90,1764,"条件唯一约束",21,INK,700)
for x,m,s in [(320,4,"同一举报人对同一目标最多一条待处理举报"),
              (975,4,"同一账号同类限制最多一条生效"),
              (1540,5,"同一对用户最多一条待处理联系申请"),
              (2150,7,"同一任务最多一条待处理取消申请和一条待处理纠纷")]:
    label(x,1764,f"M{m}",20,MODS[m][1],700,mono=True)
    label(x+46,1764,s,18,SOFT)
OUT.parent.mkdir(parents=True,exist_ok=True)
OUT.write_text("\n".join(art+["</svg>",""]),encoding="utf-8")
print(OUT, len(tables), "tables,", sum(len(row) for _,row in tables.values()), "columns,",len(drawn),"FK")

