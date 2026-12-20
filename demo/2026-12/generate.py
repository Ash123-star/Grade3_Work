"""生成 2026-12 演示素材：未入职合同、商城导入表格与跟进附件。

所有姓名、证件号、电话、公司及业务内容均为合成数据，可在演示前重新运行生成。
依赖：Python 3、python-docx、Pillow、openpyxl、本机 Chrome 或 Edge。
"""

from __future__ import annotations

import shutil
import subprocess
import tempfile
from pathlib import Path

from docx import Document
from docx.oxml.ns import qn
from docx.shared import Pt
from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent
CONTRACTS = ROOT / "contracts"
IMPORTS = ROOT / "imports"
FOLLOWUPS = ROOT / "followups"
CHROME_CANDIDATES = (
    Path(r"C:\Program Files\Google\Chrome\Application\chrome.exe"),
    Path(r"C:\Program Files (x86)\Google\Chrome\Application\chrome.exe"),
    Path(r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"),
)


def browser() -> Path:
    for path in CHROME_CANDIDATES:
        if path.exists():
            return path
    raise FileNotFoundError("未找到 Chrome 或 Edge，无法生成 PDF")


def html_pdf(name: str, html: str, target_dir: Path = CONTRACTS) -> Path:
    target = target_dir / name
    with tempfile.TemporaryDirectory(prefix="workpanel-demo-") as temporary:
        folder = Path(temporary)
        source = folder / "page.html"
        source.write_text(html, encoding="utf-8")
        profile = folder / "profile"
        result = subprocess.run(
            [
                str(browser()),
                "--headless=new",
                "--disable-gpu",
                "--no-sandbox",
                "--disable-extensions",
                "--no-pdf-header-footer",
                f"--user-data-dir={profile}",
                f"--print-to-pdf={target}",
                source.as_uri(),
            ],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            timeout=90,
        )
    if result.returncode != 0 or not target.exists() or target.stat().st_size < 1000:
        raise RuntimeError(f"PDF 生成失败: {name}\n{result.stderr[-800:]}")
    return target


PAGE_STYLE = """
@page { size: A4; margin: 20mm 22mm; }
* { box-sizing: border-box; }
body { margin: 0; color: #24312b; font-family: "Microsoft YaHei", "SimHei", sans-serif; font-size: 12pt; line-height: 1.8; }
.cover { min-height: 250mm; page-break-after: always; padding-top: 16mm; }
.brand { color: #5f7568; font-size: 11pt; letter-spacing: 0.12em; }
h1 { margin: 8mm 0 3mm; font-size: 30pt; font-weight: 700; letter-spacing: 0.12em; color: #1f3a2d; }
.subtitle { color: #6a7d72; font-size: 11pt; margin-bottom: 14mm; }
.meta { border: 1px solid #d8dfd8; border-radius: 10px; padding: 8mm 9mm; background: #fbfaf6; }
.meta p { margin: 0 0 3.2mm; }
.meta p:last-child { margin-bottom: 0; }
.label { display: inline-block; min-width: 30mm; color: #62746a; }
.value { color: #1f2c25; font-weight: 600; }
.sign { margin-top: 14mm; padding-left: 2mm; }
.sign p { margin: 0 0 4mm; }
.terms { page-break-before: always; }
.terms h2 { font-size: 15pt; color: #1f3a2d; margin: 0 0 4mm; }
.terms h3 { font-size: 12.5pt; color: #2e4a3b; margin: 5mm 0 1.5mm; }
.terms p { margin: 0 0 2.4mm; }
.foot { margin-top: 12mm; padding-top: 5mm; border-top: 1px solid #dfe5df; }
"""


def set_docx_font(document: Document) -> None:
    style = document.styles["Normal"]
    style.font.name = "Microsoft YaHei"
    style.font.size = Pt(11)
    style._element.rPr.rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")
    for name in ("Heading 1", "Heading 2"):
        heading = document.styles[name]
        heading.font.name = "Microsoft YaHei"
        heading._element.rPr.rFonts.set(qn("w:eastAsia"), "Microsoft YaHei")


def contract_html(person: dict, *, signed: str | None) -> str:
    signed_row = (
        f'<p><span class="label">签署日期</span><span class="value">：{signed}</span></p>'
        if signed
        else ""
    )
    return f"""<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><style>{PAGE_STYLE}</style></head>
<body>
  <section class="cover">
    <div class="brand">澄明数字科技 · 人力资源部</div>
    <h1>劳动合同</h1>
    <div class="subtitle">固定期限劳动合同（双方签署文本）</div>
    <div class="meta">
      <p><span class="label">合同标题</span><span class="value">：劳动合同</span></p>
      <p><span class="label">甲方（用人单位）</span><span class="value">：澄明数字科技</span></p>
      <p><span class="label">乙方（劳动者）</span><span class="value">：{person['name']}</span></p>
      <p><span class="label">姓名</span><span class="value">：{person['name']}</span></p>
      <p><span class="label">性别</span><span class="value">：{person['gender']}</span></p>
      <p><span class="label">手机号</span><span class="value">：{person['phone']}</span></p>
      <p><span class="label">身份证号</span><span class="value">：{person['id_card']}</span></p>
      <p><span class="label">部门</span><span class="value">：{person['department']}</span></p>
      <p><span class="label">组</span><span class="value">：{person['team']}</span></p>
      <p><span class="label">岗位</span><span class="value">：{person['position']}</span></p>
      <p><span class="label">开始日期</span><span class="value">：{person['starts_on']}</span></p>
      <p><span class="label">到期日</span><span class="value">：{person['ends_on']}</span></p>
      {signed_row}
    </div>
    <div class="sign">
      <p>甲方（盖章）：澄明数字科技</p>
      <p>乙方（签字）：{person['name']}</p>
    </div>
  </section>
  <section class="terms">
    <h2>劳动合同正文</h2>
    <h3>第一条 合同期限</h3>
    <p>本合同为固定期限劳动合同，合同期限自 {person['starts_on']} 起至 {person['ends_on']} 止。</p>
    <h3>第二条 工作内容与工作地点</h3>
    <p>乙方岗位：{person['position']}，所属部门：{person['department']}，所属组：{person['team']}。</p>
    <p>工作职责：{person['duties']}</p>
    <p>工作地点为上海市，因工作需要经双方协商一致可调整工作地点。</p>
    <h3>第三条 劳动报酬</h3>
    <p>甲方于每月 10 日以货币形式支付乙方上月工资。乙方税前月薪（元）：{person['salary']}。</p>
    <p>绩效奖金、津贴补贴及年度调整按公司依法制定并公示的制度执行。</p>
    <h3>第四条 工作时间与休息休假</h3>
    <p>实行标准工时制，乙方依法享有法定节假日、休息日及带薪年休假。</p>
    <h3>第五条 社会保险与福利待遇</h3>
    <p>甲方依法为乙方缴纳社会保险及住房公积金，并按公司制度提供员工福利。</p>
    <h3>第六条 劳动保护与职业培训</h3>
    <p>甲方提供必要的劳动保护条件和岗位培训，乙方应遵守安全生产及信息保密规定。</p>
    <h3>第七条 合同的变更、解除与终止</h3>
    <p>双方协商一致可以书面形式变更本合同；解除、终止及经济补偿依照法律法规和公司制度执行。</p>
    <h3>第八条 其他事项</h3>
    <p>本合同一式两份，甲乙双方各执一份，自双方签署之日起生效。未尽事宜由双方另行协商并签订书面补充协议。</p>
    <div class="foot">
      <p>甲方（盖章）：澄明数字科技</p>
      <p>乙方（签字）：{person['name']}</p>
    </div>
  </section>
</body></html>"""


def contract_docx(name: str, person: dict, *, signed: str | None) -> Path:
    document = Document()
    set_docx_font(document)
    document.add_paragraph("澄明数字科技 · 人力资源部")
    document.add_heading("劳动合同", level=0)
    document.add_paragraph("固定期限劳动合同（双方签署文本）")
    rows = [
        ("合同标题", "劳动合同"),
        ("甲方（用人单位）", "澄明数字科技"),
        ("乙方（劳动者）", person["name"]),
        ("姓名", person["name"]),
        ("性别", person["gender"]),
        ("手机号", person["phone"]),
        ("身份证号", person["id_card"]),
        ("部门", person["department"]),
        ("组", person["team"]),
        ("岗位", person["position"]),
        ("开始日期", person["starts_on"]),
        ("到期日", person["ends_on"]),
    ]
    if signed:
        rows.append(("签署日期", signed))
    for label, value in rows:
        document.add_paragraph(f"{label}：{value}")
    document.add_paragraph("甲方（盖章）：澄明数字科技")
    document.add_paragraph(f"乙方（签字）：{person['name']}")
    document.add_page_break()
    document.add_heading("劳动合同正文", level=1)
    sections = [
        ("第一条 合同期限", f"本合同为固定期限劳动合同，合同期限自 {person['starts_on']} 起至 {person['ends_on']} 止。"),
        ("第二条 工作内容与工作地点", f"乙方岗位：{person['position']}，所属部门：{person['department']}，所属组：{person['team']}。"),
        ("工作职责", person["duties"]),
        ("工作地点", "上海市，因工作需要经双方协商一致可调整工作地点。"),
        ("第三条 劳动报酬", f"甲方于每月 10 日以货币形式支付乙方上月工资。乙方税前月薪（元）：{person['salary']}。"),
        ("报酬补充", "绩效奖金、津贴补贴及年度调整按公司依法制定并公示的制度执行。"),
        ("第四条 工作时间与休息休假", "实行标准工时制，乙方依法享有法定节假日、休息日及带薪年休假。"),
        ("第五条 社会保险与福利待遇", "甲方依法为乙方缴纳社会保险及住房公积金，并按公司制度提供员工福利。"),
        ("第六条 劳动保护与职业培训", "甲方提供必要的劳动保护条件和岗位培训，乙方应遵守安全生产及信息保密规定。"),
        ("第七条 合同的变更、解除与终止", "双方协商一致可以书面形式变更本合同；解除、终止及经济补偿依照法律法规和公司制度执行。"),
        ("第八条 其他事项", "本合同一式两份，甲乙双方各执一份，自双方签署之日起生效。未尽事宜由双方另行协商并签订书面补充协议。"),
    ]
    for heading, text in sections:
        document.add_heading(heading, level=2)
        document.add_paragraph(text)
    document.add_paragraph("甲方（盖章）：澄明数字科技")
    document.add_paragraph(f"乙方（签字）：{person['name']}")
    target = CONTRACTS / name
    document.save(target)
    return target


PEOPLE = {
    "shen": {
        "name": "沈知远",
        "gender": "男",
        "phone": "13912345671",
        "id_card": "310115199008220010",
        "department": "技术研发部",
        "team": "业务研发组",
        "position": "后端开发工程师",
        "starts_on": "2026-12-21",
        "ends_on": "2029-12-20",
        "salary": "12800.00",
        "duties": "负责客户服务平台后端接口开发、数据核对与权限校验，参与需求评审、联调测试和上线检查。",
    },
    "gu": {
        "name": "顾清禾",
        "gender": "女",
        "phone": "13912345672",
        "id_card": "330106199304160021",
        "department": "客户交付部",
        "team": "客户实施组",
        "position": "客户实施顾问",
        "starts_on": "2026-12-22",
        "ends_on": "2029-12-21",
        "salary": "9600.50",
        "duties": "负责客户上线配置、数据导入核对、操作培训与交付验收，整理问题清单并跟进闭环。",
    },
    "shen_update": {
        "name": "沈知远",
        "gender": "男",
        "phone": "13912345671",
        "id_card": "310115199008220010",
        "department": "技术研发部",
        "team": "业务研发组",
        "position": "高级后端开发工程师",
        "starts_on": "2026-12-21",
        "ends_on": "2029-12-20",
        "salary": "14600.00",
        "duties": "负责客户服务平台架构设计、核心接口开发、数据一致性治理与研发质量复核，指导团队完成版本交付。",
    },
    "shen_same_name": {
        "name": "沈知远",
        "gender": "男",
        "phone": "13912345673",
        "id_card": "310115199108150013",
        "department": "技术研发部",
        "team": "业务研发组",
        "position": "后端开发工程师",
        "starts_on": "2026-12-21",
        "ends_on": "2029-12-20",
        "salary": "11800.00",
        "duties": "负责内部运营工具后端开发、数据报表核对和日常运维支持。",
    },
}


def build_contracts() -> None:
    html_pdf("劳动合同-沈知远.pdf", contract_html(PEOPLE["shen"], signed="2026-12-18"))
    contract_docx("劳动合同-顾清禾.docx", PEOPLE["gu"], signed="2026-12-19")
    html_pdf("劳动合同-沈知远-修订.pdf", contract_html(PEOPLE["shen_update"], signed="2026-12-20"))
    html_pdf("劳动合同-顾清禾-缺签署日期.pdf", contract_html(PEOPLE["gu"], signed=None))
    html_pdf("劳动合同-沈知远-同名待核对.pdf", contract_html(PEOPLE["shen_same_name"], signed="2026-12-18"))


HEADERS = [
    "序号",
    "用户名称",
    "会员到期日",
    "会员备注",
    "会员权益已省金额",
    "活动参与次数",
    "是否中奖",
    "订单编号",
    "收货人",
    "手机号",
    "收货地址",
    "交易单号",
    "快递公司",
    "快递单号",
    "商品信息",
    "订单金额",
    "实付金额",
    "订单状态",
    "下单时间",
    "支付状态",
]
SHEET = "宇宙大爆炸和星球大战订单"


def order_sheet(name: str, orders: list[dict]) -> Path:
    workbook = Workbook()
    sheet = workbook.active
    sheet.title = SHEET
    sheet.append(HEADERS)
    header_fill = PatternFill("solid", fgColor="F3F0E4")
    for cell in sheet[1]:
        cell.font = Font(name="Microsoft YaHei", bold=True, size=11)
        cell.fill = header_fill
        cell.alignment = Alignment(horizontal="center", vertical="center")
    for index, order in enumerate(orders, start=1):
        sheet.append(
            [
                index,
                order["user"],
                "2027-12-31",
                order["user"],
                order["saved"],
                "1",
                order["won"],
                order["order_no"],
                order["user"],
                order["phone"],
                order["address"],
                order["trade_no"],
                "无需配送",
                "",
                order["product"],
                order["amount"],
                "0.00",
                "已完成",
                order["ordered_at"],
                "已支付",
            ]
        )
    for row in sheet.iter_rows(min_row=2):
        for cell in row:
            cell.font = Font(name="Microsoft YaHei", size=10)
            cell.number_format = "@"
    widths = [6, 22, 14, 22, 16, 12, 10, 24, 22, 15, 32, 22, 14, 14, 26, 12, 12, 12, 22, 12]
    for column, width in zip("ABCDEFGHIJKLMNOPQRST", widths):
        sheet.column_dimensions[column].width = width
    sheet.freeze_panes = "A2"
    target = IMPORTS / name
    workbook.save(target)
    return target


def build_imports() -> None:
    opening = [
        dict(user="林悦", saved="2000.00", won="是", order_no="XM-20261220-0001", phone="13800001001",
             address="上海市徐汇区预约接待中心", trade_no="TXN202612200001", product="年度会员续期服务",
             amount="2000.00", ordered_at="2026-12-20 09:10:00"),
        dict(user="陈嘉宁", saved="1500.00", won="是", order_no="XM-20261220-0002", phone="13800001002",
             address="上海市静安区预约接待中心", trade_no="TXN202612200002", product="年度会员续期服务",
             amount="1500.00", ordered_at="2026-12-20 09:25:00"),
        dict(user="周沐", saved="0.00", won="否", order_no="XM-20261220-0003", phone="13800001003",
             address="上海市长宁区预约接待中心", trade_no="TXN202612200003", product="主题沙龙参与名额",
             amount="2000.00", ordered_at="2026-12-20 09:40:00"),
        dict(user="星澜文化有限公司", saved="1600.00", won="是", order_no="XM-20261220-0004", phone="13800001004",
             address="上海市浦东新区预约接待中心", trade_no="TXN202612200004", product="企业年度会员服务",
             amount="1600.00", ordered_at="2026-12-20 10:05:00"),
        dict(user="青禾科技有限公司", saved="1800.00", won="是", order_no="XM-20261220-0005", phone="13800001005",
             address="上海市徐汇区预约接待中心", trade_no="TXN202612200005", product="企业年度会员服务",
             amount="1800.00", ordered_at="2026-12-20 10:20:00"),
    ]
    redeeming = [
        dict(user="林悦", saved="1280.50", won="是", order_no="XM-20261220-0101", phone="13800001001",
             address="上海市徐汇区预约接待中心", trade_no="TXN202612200101", product="私宴席位预约",
             amount="1280.50", ordered_at="2026-12-20 11:00:00"),
        dict(user="陈嘉宁", saved="1750.75", won="是", order_no="XM-20261220-0102", phone="13800001002",
             address="上海市静安区预约接待中心", trade_no="TXN202612200102", product="演出门票兑换",
             amount="1750.75", ordered_at="2026-12-20 11:15:00"),
        dict(user="周沐", saved="990.00", won="是", order_no="XM-20261220-0103", phone="13800001003",
             address="上海市长宁区预约接待中心", trade_no="TXN202612200103", product="茶歇与导览服务",
             amount="990.00", ordered_at="2026-12-20 11:30:00"),
        dict(user="星澜文化有限公司", saved="1280.50", won="是", order_no="XM-20261220-0104", phone="13800001004",
             address="上海市浦东新区预约接待中心", trade_no="TXN202612200104", product="企业专场活动权益",
             amount="1280.50", ordered_at="2026-12-20 11:45:00"),
        dict(user="青禾科技有限公司", saved="0.00", won="否", order_no="XM-20261220-0105", phone="13800001005",
             address="上海市徐汇区预约接待中心", trade_no="TXN202612200105", product="参访接待服务",
             amount="1200.00", ordered_at="2026-12-20 12:00:00"),
    ]
    order_sheet("01-线上商城订单-会员开通与续费.xlsx", opening)
    order_sheet("02-线上商城订单-会员权益兑现.xlsx", redeeming)


def build_followups() -> None:
    font_path = next(
        (p for p in (Path(r"C:\Windows\Fonts\msyh.ttc"), Path(r"C:\Windows\Fonts\simhei.ttf")) if p.exists()),
        None,
    )
    image = Image.new("RGB", (1100, 700), "#f6f3e8")
    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle((44, 44, 1056, 656), radius=32, fill="#fffdf8", outline="#d8caa8", width=4)
    draw.rounded_rectangle((88, 96, 620, 322), radius=24, fill="#eef3e8")
    draw.ellipse((742, 118, 942, 318), fill="#f2cf7e")
    draw.rounded_rectangle((742, 360, 1000, 574), radius=24, fill="#e6efe7")
    title_font = ImageFont.truetype(str(font_path), 44) if font_path else ImageFont.load_default()
    body_font = ImageFont.truetype(str(font_path), 28) if font_path else ImageFont.load_default()
    small_font = ImageFont.truetype(str(font_path), 23) if font_path else ImageFont.load_default()
    draw.text((120, 150), "门店走访现场", fill="#24473a", font=title_font)
    draw.text((120, 228), "确认宴请区域与服务流程", fill="#4f6f60", font=body_font)
    draw.text((120, 420), "走访日期：2026-12-20", fill="#3f584d", font=body_font)
    draw.text((120, 474), "接待安排：提前一天确认时间与人数", fill="#5c7468", font=small_font)
    draw.text((120, 524), "现场记录：签到、动线与餐食偏好已核对", fill="#5c7468", font=small_font)
    draw.text((792, 440), "年度客户回访", fill="#355447", font=body_font)
    image.save(FOLLOWUPS / "门店走访现场.png")

    html_pdf(
        "年度合作方案.pdf",
        f"""<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><style>{PAGE_STYLE}</style></head>
<body><div class="cover"><div class="brand">客户服务方案</div><h1>年度合作方案</h1>
<div class="meta"><p><span class="label">客户</span><span class="value">：林悦</span></p>
<p><span class="label">方案周期</span><span class="value">：2027-01-01 至 2027-12-31</span></p>
<p><span class="label">服务内容</span><span class="value">：会员权益、主题沙龙、私宴预约与年度回访</span></p></div>
<div class="terms"><h2>执行安排</h2><h3>一、会员权益使用安排</h3><p>按季度确认演出、沙龙与宴请计划，活动前完成名单与到场时间核对。</p>
<h3>二、宴请与到店服务计划</h3><p>提前确认人数、饮食偏好与接待区域，活动结束后两日内完成回访。</p>
<h3>三、续期与回访节奏</h3><p>每季度安排一次服务复盘，到期前 60 天沟通续期方案。</p></div></div>
</body></html>""",
        FOLLOWUPS,
    )

    document = Document()
    set_docx_font(document)
    document.add_heading("服务清单", level=1)
    document.add_paragraph("一、会员权益使用说明与核销流程")
    document.add_paragraph("二、宴请预约、接待与现场确认")
    table = document.add_table(rows=4, cols=3)
    table.style = "Table Grid"
    for index, value in enumerate(("服务模块", "完成标准", "负责人")):
        table.cell(0, index).text = value
    rows = [
        ("预约确认", "提前一天确认时间与人数", "客户实施顾问"),
        ("到店接待", "完成签到与需求记录", "现场接待"),
        ("活动回访", "活动后两日内回传纪要", "客户经理"),
    ]
    for row_index, row in enumerate(rows, start=1):
        for column_index, value in enumerate(row):
            table.cell(row_index, column_index).text = value
    document.save(FOLLOWUPS / "服务清单.docx")

    workbook = Workbook()
    sheet = workbook.active
    sheet.title = "服务进度"
    sheet.append(["日期", "事项", "负责人", "状态", "说明"])
    for row in [
        ("2026-12-05", "季度需求访谈", "客户经理", "已完成", "确认年度活动偏好与接待要求"),
        ("2026-12-10", "会员权益核对", "客户实施顾问", "已完成", "核对剩余额度与使用记录"),
        ("2026-12-18", "年度方案沟通", "客户经理", "已完成", "确认 2027 年度合作方案"),
        ("2026-12-20", "门店走访", "客户实施顾问", "已完成", "确认宴请区域与服务流程"),
        ("2026-12-28", "年度活动邀约", "客户经理", "待执行", "发送活动邀请并确认出席人数"),
    ]:
        sheet.append(row)
    for cell in sheet[1]:
        cell.font = Font(name="Microsoft YaHei", bold=True)
    for column, width in zip("ABCDE", (14, 20, 18, 12, 44)):
        sheet.column_dimensions[column].width = width
    workbook.save(FOLLOWUPS / "服务进度表.xlsx")


def main() -> None:
    for folder in (CONTRACTS, IMPORTS, FOLLOWUPS):
        if folder.exists():
            shutil.rmtree(folder)
        folder.mkdir(parents=True, exist_ok=True)
    build_contracts()
    build_imports()
    build_followups()
    for path in sorted(ROOT.rglob("*")):
        if path.is_file() and path.name != Path(__file__).name:
            print(f"{path.relative_to(ROOT)}  {path.stat().st_size} bytes")


if __name__ == "__main__":
    main()
