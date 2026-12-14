// Synthetic data from the approved HTML prototype. Never used in live mode.
const crmDemoFixture = r'''
{
  "customers": [
    {
      "id": "lin",
      "name": "林小满",
      "type": "个人",
      "initial": "林",
      "subtitle": "商城会员 · 演出年卡",
      "owner": "陈晨",
      "since": "2025.06.18",
      "pending": 2,
      "contact": "138 **** 0268",
      "note": "偏好周末场次；服务安排以本人确认结果为准。",
      "members": [
        "club",
        "annual"
      ]
    },
    {
      "id": "heyu",
      "name": "禾屿设计工作室",
      "type": "企业",
      "initial": "禾",
      "subtitle": "企业参访 · 主题沙龙",
      "owner": "许禾",
      "since": "2025.09.12",
      "pending": 1,
      "contact": "021 **** 0620",
      "note": "企业联系人分工不同，活动通知由项目联系人统一接收。",
      "members": []
    },
    {
      "id": "zhou",
      "name": "周知夏",
      "type": "个人",
      "initial": "周",
      "subtitle": "演出年卡 · 私宴服务",
      "owner": "陈晨",
      "since": "2025.03.10",
      "pending": 0,
      "contact": "139 **** 0526",
      "note": "年卡已到期，历史使用记录继续保留。",
      "members": [
        "expired"
      ]
    },
    {
      "id": "qingshan",
      "name": "青山文化",
      "type": "企业",
      "initial": "青",
      "subtitle": "沙龙 · 企业合作",
      "owner": "许禾",
      "since": "2026.02.16",
      "pending": 0,
      "contact": "020 **** 0719",
      "note": "合作资料由公司业务负责人维护。",
      "members": []
    },
    {
      "id": "shen",
      "name": "沈予安",
      "type": "个人",
      "initial": "沈",
      "subtitle": "商城会员",
      "owner": "陈晨",
      "since": "2026.07.02",
      "pending": 0,
      "contact": "136 **** 0319",
      "note": "暂无补充说明。",
      "members": [
        "club"
      ]
    },
    {
      "id": "yun",
      "name": "云间科技有限公司",
      "type": "企业",
      "initial": "云",
      "subtitle": "企业参访",
      "owner": "许禾",
      "since": "2026.10.20",
      "pending": 0,
      "contact": "010 **** 0921",
      "note": "企业参访资料已归档。",
      "members": []
    }
  ],
  "qualifications": {
    "club": {
      "name": "拾光商城会员",
      "source": "商城会员体系",
      "status": "有效",
      "from": "2026.06.18",
      "until": "2027.06.17",
      "benefits": [
        [
          "会员专属选品",
          "有效期内可享",
          "不限次"
        ],
        [
          "专属咨询服务",
          "按约定预约",
          "不限次"
        ]
      ],
      "history": [
        [
          "2026.11.18",
          "已享用会员专属选品"
        ],
        [
          "2026.10.08",
          "专属咨询服务已完成"
        ]
      ]
    },
    "annual": {
      "name": "星光演出年卡",
      "source": "线下演出 · 计次资格",
      "status": "有效",
      "from": "2026.01.01",
      "until": "2026.12.31",
      "benefits": [
        [
          "演出入场权益",
          "已用 4 次 / 共 6 次",
          "余 2 次"
        ],
        [
          "演出预约咨询",
          "有效期内可享",
          "不限次"
        ]
      ],
      "history": [
        [
          "2026.10.18",
          "秋日音乐现场 · 入场核销 1 次"
        ],
        [
          "2026.08.09",
          "夏夜音乐会 · 入场核销 1 次"
        ],
        [
          "2026.05.16",
          "城市之声 · 入场核销 1 次"
        ],
        [
          "2026.03.21",
          "春日音乐会 · 入场核销 1 次"
        ]
      ]
    },
    "expired": {
      "name": "星光演出年卡",
      "source": "线下演出 · 历史资格",
      "status": "已到期",
      "from": "2025.11.01",
      "until": "2026.10.31",
      "benefits": [
        [
          "演出入场权益",
          "历史已用 5 次 / 共 6 次",
          "已失效"
        ]
      ],
      "history": [
        [
          "2026.09.20",
          "周末音乐现场 · 入场核销 1 次"
        ]
      ]
    }
  }
}
''';
