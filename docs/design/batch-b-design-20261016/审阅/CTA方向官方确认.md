CONFIRMED

# B/global-design-cta-confirmation-official — CTA 元数据最小 diff 独立确认（DeepSeek 官方线路）

本轮为全新独立小范围确认者（deepseek/deepseek-flash），非生成者、非接续复算者。结论仅覆盖“两主题 CTA 行 fg/bg 方向澄清 + 两条 target_binding + 两处根语义注解”这一最小 diff 及其保护；**不是**用户批准、**不**表示 App 已实施、**不**关闭 B 批、其它实现门保留。

## 0 身份 / 范围 / 写域 / 输入

- 线路：当前执行即官方线路（父记录 config-scope-verification.json：唯一变更键 delegation.provider=deepseek、model=deepseek-flash、fallback=[]；official-request-probe.json 记 HTTP200/response_model=deepseek-flash/OK——均为只读引用，本轮未改配置、未复跑探针、未启动任何其它模型）。旧材料中的 mozi/旧 writer/模型条款属历史表述，不据以退回旧线路。
- 与旧任务隔离：被请求取消的 Mozi 域 `B/global-design-cta-confirmation/` **未读、未写、未等待**；其产物未进入本结论。全部输出仅落 `B/global-design-cta-confirmation-official/`。
- 真实输入（只读）：`B/controller-verify/final-design-20261016/` 的 cta-metadata-confirmation-package.md、cta-metadata-triage.json、presentation-change-verification.json、cta-confirmation-brief.md、preview-composite-diagnostic.json、official-provider-switch/ 官方 brief 与两条记录；原 canonical7 `B/global-design-corrected/*`；新域 `B/global-design-presented/*`；原 review `B/global-design-mozi-scoped-review/review.md`；`B/progress.md`。共 24 个输入件进出哈希见 evidence/protect_before.json 与 protect_compare.json。
- 未做：Git 写、Gradle/App 测试构建、设备/ADB/DB/API/网络探查、安装、发信、其它模型 CLI、再委派、问用户、配置/技能/记忆写。未重跑 191/5049、未重做前一完整审阅。Python 全部 `-B`（sys.dont_write_bytecode=True）。
- 自建核验：**77 项检查 / 0 失败**（scripts/cta_verify.py；evidence/verify_results.json、run_verify.txt）。首两轮曾因确认器自身缺陷（期望路径缺前导 “/”、将 coverage 的 ADD 误作 diff 比较）出现 4 项假失败，修正确认器后 0 失败——核验器缺陷如实留痕，非候选数据问题。

## 1 项1 —— 两主题绑定 + 自有 WCAG 复算：成立

- 权威 token（token-proposal.json，逐字节未变）：light `attentionOn #FFFFFF`、`attentionFillStrong #C15024`；dark `attentionOn #0C213C`、`attentionFill #F8EBE3`；`2_component.AppButton.cta`=“亮 attentionFillStrong / 暗 attentionFill + attentionOn”。
- 实际行（contrast-matrix.json › rows，id 唯一）：`L-BTN-cta`(rows[86]) **fg=attentionOn #FFFFFF、bg=attentionFillStrong #C15024**；`D-BTN-cta`(rows[105]) **fg=attentionOn #0C213C、bg=attentionFill #F8EBE3**。token 名与 hex 逐项相等；threshold 4.5 / pass true / class gate / scope target 保持。
- 自有 WCAG2.1 相对亮度复算（自实现，非引用）：L=4.729271116…（存 4.7293）、D=13.850509993…（存 13.8505），均 ≤5.1e-5 容差内一致；新旧 ratio 逐位相等（不变、无门变化）。
- **方向不靠“比值相同”**：ratio 数学上对称（fg/bg 互换后同为 4.729271…/13.850510…，对称事实已存档）。方向依据独立证据链：(a) spec:158“亮 `attentionFillStrong #C15024` / 暗 `attentionFill #F8EBE3` + `attentionOn`”与 spec:157“填充 `primary=infoText` + 前景 `onPrimary`”——“+”后为前景/内容色 ⇒ 前景=attentionOn、容器=fill；(b) palette 命名语义 `on*`=内容色、`Fill*`=容器色；(c) 矩阵同形行群惯例：pressed fg=onPrimary/bg=lerp、chip fg=onSecondaryContainer/bg=secondaryContainer、spinner 契约 fg=onPrimary/bg=button-primary、drag-contract-3 同色对 fg=#FFFFFF/bg=#C15024——内容色在 fg、容器在 bg。修复后两行与该群一致。
- 观察（信息性，非本 diff 缺陷）：`L/D-BTN-default`、`L/D-BTN-danger` 四行仍为“填充角色名在 fg、on 角色名在 bg”的既有标注（如 L-BTN-default fg=primary #164E8C / bg=onPrimary #FFFFFF；其 on 值与页面色数值相同，可在“填充块对页面底”读法下自洽）。数值/比值/门不受影响、本轮未改（验收2 要求保持）；如父欲全矩阵统一“文字前景在 fg”口径，属另立后续小项，不在本轮。

## 2 项2 —— diff 精确性 / 5 文件逐字 / 212 保留：成立

- 结构级 diff（parsed JSON 全树，deep_diff）：contrast-matrix.json 恰 **10 处标量变更**=rows[86]、rows[105] 各 {fg,fgHex,bg,bgHex,note}，加 **1 处根键新增** `coverage_consumers_semantics`（悬挂 rows 后）；无其它增/删/改。coverage-disposition.json **值变更 0**、根键新增 `field_semantics`、行级新增恰 **2 条** `target_binding`（rows[55]=L-FILLON-attention、rows[134]=D-FILLON-attention）；无删除。
- 文本级：两文件均满足 `json.dumps(indent=2, ensure_ascii=False)` 逐字节往返（格式规范化），故语义 diff=文本 diff；归一化 diff 与父包声明逐行一致（hunks 行号 2573/2585/3048/3060/9330 与 1236/2938/4621）。存档 evidence/actual_diff_*.diff。
- 其余 5 文件（spec-review-candidate.md、token-proposal.json、component-contracts.json、cue-schema.json、resolution-map.md）新旧**逐字节相等**（sha 两两相等且与父记录相等）——R2/48槽/m3_compile_gate 等 token 侧内容随之未变；两新文件 sha 与父记录相等。
- 212 旧义务：212/212、old_id 唯一 212；除上述 2 行仅**新增** target_binding（各自旧键全保留且值相等）外，其余 210 行 deep-equal；矩阵非 CTA 行 152 行逐字段相等。D 的历史 `state/ground`=“attentionOn on attentionFillStrong” **未被改写**。
- 无调色：矩阵全文 hex 多重集新旧相等；coverage hex 多重集增量恰为两条 target_binding 内 4 个值（#FFFFFF/#C15024/#0C213C/#F8EBE3），全部 ∈ token 值集合。
- EOL/尺寸差被算术解释（不涉色值）：matrix 318944→310088B（旧 9334 个 CRLF 全 LF 化释放 9334B，声明内容净增 478B；恒等式 309610+9334=318944、310088+0=310088 成立）；coverage 185425→181775B（释放 4609B，净增 959B）。与“新域允许 LF、语义为准”的声明一致。
- 父记录交叉：triage 的 before/after 全键与实际行逐字段相等、ratio_unchanged 成立；presentation-change-verification.json 四项布尔与我的独立结果互相印证。

## 3 项3 —— 原 Minor 闭合：成立（按“注明”分支）

- 原审阅（global-design-mozi-scoped-review/review.md §7 Minor-1）原文：D-FILLON-attention 的 ground/state 写 attentionFillStrong 与目标行实际 attentionFill 不一致；可选最小修法=改串或**注明 ground 表“旧义务底”**；明确不涉色值/门。
- 交付：未改历史串，以两层注解闭合——coverage 根 `field_semantics`（“state/ground/fg_role/consumer 为旧义务语义标签，不是 destination 最终前景/背景；禁止据此覆盖当前组件 token”）+ 每条 `target_binding`（显式当前 fg/bg 与 hex）；矩阵根 `coverage_consumers_semantics` 同步回指。
- 闭合性核验：binding 与矩阵行逐字段闭合（foreground/background_token/hex == 行 fg/bg 值），包含 Minor 特有的 D 案例（旧 ground=Strong 保留、当前绑定=Fill 显式并存）。满足原审阅“注明”可选修法且更明确；Minor-1 对本轮 diff 闭合，无需改色值或扩行。级别维持原描述性（非门）。

## 4 项4 —— 原输入未动：成立

- 原 canonical7：现值 sha/size 与父记录逐件相等（spec 086cc0…、token ab0301…、matrix cbbe26…、coverage 9eb7f4…、component 9826ec…、cue 0e3544…、resolution cc59c1…）；原 review.md sha=85bf77…/14377B 与 triage 记录相等；presented 5 个恢复件 mtime_ns 与原件相等（copy2 恢复成立）、7 件 sha 与父记录相等。
- 进出保护：evidence/protect_before.json（24 件只读输入 + run_start）→ protect_compare.json：窗口内 23/24 件 sha/size 不变；唯一变动 `B/progress.md`（6473→6564B、sha 49c83d86…→6e0ddbc7…、mtime 11:14:51）系**控制器活记录由其所有者（控制器）**本窗口前移更新（台账含官方任务/旧任务中断实收），**非本确认者写入**；本确认者对 24 件输入零写入。仓库写仅落 `global-design-cta-confirmation-official/`，域外 mtime 新鲜件仅 progress.md 一件（run_protect_after.txt）。

## 5 新问题分级

- Critical/Important：**无**。Minor：**无**（无新增缺陷；原 Minor-1 已按 §3 闭合）。信息性：§1 末段 default/danger 标注方向族群差异（无门/数值影响、本轮未改）；两新文件 LF 化与尺寸差（声明内、允许项）。

## 6 边界

本确认仅针对该最小 diff（两行方向澄清、两条 target_binding、两处根注解）在真实只读输入上的数据/文档一致性；**不构成用户批准、不授权/不代表 App 实施、不关闭 B 批、不改任何色值/语义/组件合同**；实现门与未测项（Gradle/真机/像素/接线等）保持。证据：本域 scripts/{cta_verify.py, scan_rows.py}、evidence/{verify_results.json(77/0)、run_verify.txt、actual_diff_contrast-matrix.diff、actual_diff_coverage-disposition.diff、row_scan.txt、protect_before.json、protect_compare.json、run_protect_after.txt}。

**Task quality: Approved**
