import json
import urllib.request

prescriptions = [
    {
        "name": "麻黄汤",
        "description": "发汗解表，宣肺平喘。主治外感风寒表实证。",
        "indications": "恶寒发热、头痛身痛、无汗而喘、舌苔薄白、脉浮紧",
        "herbs": "麻黄,桂枝,杏仁,甘草",
        "usageGuide": "水煎服，每日一剂，分两次温服",
        "contraindications": "表虚自汗、阴虚盗汗、肺虚咳喘者忌用",
        "status": "PUBLISHED"
    },
    {
        "name": "六味地黄丸",
        "description": "滋阴补肾。主治肾阴亏虚证。",
        "indications": "腰膝酸软、头晕目眩、耳鸣耳聋、盗汗遗精、消渴、舌红少苔、脉沉细数",
        "herbs": "熟地黄,山萸肉,山药,泽泻,牡丹皮,茯苓",
        "usageGuide": "每次6-9克，每日2-3次，空腹温水送服",
        "contraindications": "脾胃虚寒、食少便溏者慎用",
        "status": "PUBLISHED"
    },
    {
        "name": "银翘散",
        "description": "辛凉解表，清热解毒。主治风热表证。",
        "indications": "发热微恶寒、头痛口渴、咳嗽咽痛、舌尖红、苔薄白或薄黄、脉浮数",
        "herbs": "金银花,连翘,薄荷,荆芥,牛蒡子,甘草,桔梗,淡竹叶,芦根",
        "usageGuide": "水煎服，每日一剂，分2-3次温服",
        "contraindications": "风寒表证忌用",
        "status": "PUBLISHED"
    },
    {
        "name": "归脾汤",
        "description": "益气补血，健脾养心。主治心脾两虚证。",
        "indications": "心悸失眠、食少体倦、面色萎黄、便血崩漏、舌淡苔白、脉细弱",
        "herbs": "白术,人参,黄芪,当归,茯神,酸枣仁,龙眼肉,木香,炙甘草,远志",
        "usageGuide": "加生姜5片、大枣3枚，水煎服，每日一剂",
        "contraindications": "实热证、外感发热者忌用",
        "status": "PUBLISHED"
    },
    {
        "name": "天麻钩藤饮",
        "description": "平肝熄风，清热安神。主治肝阳上亢证。",
        "indications": "头痛眩晕、耳鸣目胀、失眠多梦、面红目赤、舌红苔黄、脉弦数",
        "herbs": "天麻,钩藤,石决明,山栀,黄芩,川牛膝,杜仲,益母草,桑寄生,夜交藤,茯神",
        "usageGuide": "水煎服，每日一剂，分两次温服",
        "contraindications": "虚寒证忌用",
        "status": "PUBLISHED"
    },
    {
        "name": "逍遥散",
        "description": "疏肝解郁，健脾养血。主治肝郁脾虚证。",
        "indications": "两胁胀痛、嗳气叹息、情志抑郁、月经不调、舌淡红、脉弦",
        "herbs": "柴胡,当归,白芍,白术,茯苓,甘草,薄荷,煨生姜",
        "usageGuide": "水煎服，每日一剂，分两次温服",
        "contraindications": "阴虚火旺者慎用",
        "status": "PUBLISHED"
    },
    {
        "name": "血府逐瘀汤",
        "description": "活血化瘀，行气止痛。主治胸中血瘀证。",
        "indications": "胸痛头痛日久不愈、痛如针刺有定处、舌质紫暗或有瘀点、脉涩",
        "herbs": "桃仁,红花,当归,生地黄,川芎,赤芍,牛膝,桔梗,柴胡,枳壳,甘草",
        "usageGuide": "水煎服，每日一剂，分两次温服",
        "contraindications": "孕妇忌用、出血倾向者慎用",
        "status": "PUBLISHED"
    },
    {
        "name": "小柴胡汤",
        "description": "和解少阳。主治伤寒少阳证。",
        "indications": "寒热往来、胸胁苦满、心烦喜呕、口苦咽干、舌苔薄白、脉弦",
        "herbs": "柴胡,黄芩,人参,半夏,甘草,生姜,大枣",
        "usageGuide": "水煎服，每日一剂，分两次温服",
        "contraindications": "阴虚血燥者慎用",
        "status": "PUBLISHED"
    }
]

url = "http://localhost:8080/api/prescriptions/templates"
for p in prescriptions:
    data = json.dumps(p, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(url, data=data, method="POST")
    req.add_header("Content-Type", "application/json; charset=utf-8")
    with urllib.request.urlopen(req) as resp:
        result = json.loads(resp.read().decode("utf-8"))
        print(f"Created: {p['name']} -> id={result['data']}")
