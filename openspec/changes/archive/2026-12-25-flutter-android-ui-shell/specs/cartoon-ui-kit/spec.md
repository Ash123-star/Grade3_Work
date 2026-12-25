# 卡通风格 UI 包

## ADDED Requirements

### Requirement: 统一视觉令牌
The UI kit SHALL expose theme tokens for background, brand, semantic states, text, border, radius, elevation, typography, and spacing through Material 3 extensions.

#### Scenario: Render a feature page
- **WHEN** any feature page is rendered
- **THEN** its cards, buttons, labels, and empty states use the shared tokens rather than feature-local color literals

### Requirement: 本地素材与署名
The UI kit SHALL load cartoon icons from local assets and SHALL include the OpenMoji CC BY-SA 4.0 attribution record.

#### Scenario: Build without network
- **WHEN** the application is built in an environment without network access
- **THEN** all referenced illustrations and icons still render from bundled assets

### Requirement: 双端界面须先确认高保真原型

P0。每批 Web 或移动前端修改 MUST 先和用户讨论，再制作高保真原型，明确确认后才可调整该范围内的产品界面。

#### Scenario: 准备修改
- **WHEN** 讨论用户路径、层级、尺寸、控件及异常交互后
- **THEN** 提供可操作的高保真原型，覆盖正常、长文本、空、加载、失败、失权和关键状态转换；记录确认的版本与范围。

#### Scenario: 未确认或范围变化
- **WHEN** 仅有需求冻结、历史原型、内部评审或用户没有回复
- **THEN** 不得修改产品前端；原型有实质变更须先重新核对。

### Requirement: 双端统一模板与稳定布局

P0。两端 SHALL 沿用现有移动卡通手帐风格，同类表单、详情、树选、列表、弹窗、附件和状态反馈共用各端通用组件。

#### Scenario: 密集信息
- **WHEN** 进入字段多的页面或展开子组
- **THEN** 对齐标题、值和动作，分层折叠、下拉和树选；保留摘要、已选数和关键动作。字段旁显示必填或选填，条件变化同步标注。

#### Scenario: 填写受阻
- **WHEN** 漏填必填项或操作不可用
- **THEN** 显示具体原因并定位到对应分组，不能只将按钮变灰；保留合法输入。

#### Scenario: 尺寸和可访问性
- **WHEN** 缩放、加载、长内容、不同分辨率或字体变化
- **THEN** 按方案 §9.4 固定组件规格并预留空间，必要时分区滚动、换行或展开，避免无关区块跳动、裁切与遮挡。

### Requirement: 填写其他选项的具体内容

P0。Web 与移动端的单选或多选业务字段提供“其他”时，选中该项后 SHALL 在当前字段下方展开补充输入框。说明默认选填，字段已有明确必填规则时按该规则标注和校验。说明 MUST 与原字段共用可见范围。

#### Scenario: 选择其他后填写并回看
- **WHEN** 跟进方式选择“其他”，填写“视频会议”并保存
- **THEN** 有权查看该字段的人能看到“其他：视频会议”，再次编辑时回填说明；没有权限的人不能读取说明。

#### Scenario: 取消其他或改选已有选项
- **WHEN** 用户取消勾选“其他”或将跟进方式改为“电话”
- **THEN** 收起输入框，不提交旧说明；保存后重新打开也不显示旧说明，多选字段保留其余选项。

#### Scenario: 选填说明留空
- **WHEN** 用户选中“其他”，未填写选填说明或只输入空格
- **THEN** 允许保存，回看时只显示“其他”。
