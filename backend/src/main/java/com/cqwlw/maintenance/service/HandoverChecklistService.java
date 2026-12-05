package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.HandoverArchive;
import com.cqwlw.maintenance.entity.HandoverCheck;
import com.cqwlw.maintenance.entity.HandoverCheckItem;
import com.cqwlw.maintenance.entity.HandoverOrder;
import com.cqwlw.maintenance.entity.HandoverRectification;
import com.cqwlw.maintenance.entity.HandoverSign;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.mapper.HandoverArchiveMapper;
import com.cqwlw.maintenance.mapper.HandoverCheckItemMapper;
import com.cqwlw.maintenance.mapper.HandoverCheckMapper;
import com.cqwlw.maintenance.mapper.HandoverOrderMapper;
import com.cqwlw.maintenance.mapper.HandoverRectificationMapper;
import com.cqwlw.maintenance.mapper.HandoverSignMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class HandoverChecklistService {

    public static final String QUALIFIED = "QUALIFIED";
    public static final String RECTIFY = "RECTIFY";
    public static final String DISQUALIFIED = "DISQUALIFIED";
    public static final String CONDITIONAL = "CONDITIONAL";
    private static final String INSPECTING = "INSPECTING";
    private static final String RECTIFYING = "RECTIFYING";
    private static final String PENDING_CONFIRM = "PENDING_CONFIRM";
    private static final String ARCHIVED = "ARCHIVED";
    private static final String PASS = "PASS";
    private static final String FAIL = "FAIL";
    private static final String NA = "NA";
    private static final List<String> REQUIRED_SIGN_NODES = List.of(
            "INSTALLER_HANDOVER", "MAINTENANCE_ASSIGN", "SITE_INSPECT", "MAINTENANCE_CONFIRM");

    private final HandoverOrderMapper orderMapper;
    private final HandoverCheckMapper checkMapper;
    private final HandoverCheckItemMapper itemMapper;
    private final HandoverRectificationMapper rectMapper;
    private final HandoverSignMapper signMapper;
    private final HandoverArchiveMapper archiveMapper;
    /** 留痕身份取登录人；单测未注入时回退请求体。 */
    private EmployeeMapper employeeMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setEmployeeMapper(EmployeeMapper employeeMapper) {
        this.employeeMapper = employeeMapper;
    }

    public HandoverChecklistService(HandoverOrderMapper orderMapper, HandoverCheckMapper checkMapper,
                                    HandoverCheckItemMapper itemMapper, HandoverRectificationMapper rectMapper,
                                    HandoverSignMapper signMapper, HandoverArchiveMapper archiveMapper) {
        this.orderMapper = orderMapper;
        this.checkMapper = checkMapper;
        this.itemMapper = itemMapper;
        this.rectMapper = rectMapper;
        this.signMapper = signMapper;
        this.archiveMapper = archiveMapper;
    }

    /** 进入 INSPECTING 时生成 74 项草稿（不随查验人变动重建）。 */
    @Transactional
    public HandoverCheck generateChecklist(String handoverId) {
        HandoverOrder o = requireOrder(handoverId);
        HandoverCheck existing = latestCheck(handoverId);
        if (existing != null) {
            long cnt = itemMapper.selectCount(new LambdaQueryWrapper<HandoverCheckItem>()
                    .eq(HandoverCheckItem::getCheckId, existing.id));
            if (cnt > 0) {
                return existing; // 已有清单任意状态可读（整改/待确认/归档态查看）
            }
            // 历史缺陷行自愈：result 未置空串时代生成失败留下的 0 项清单——查验中删除重建（幂等）；
            if (!INSPECTING.equals(o.status)) {
                return existing;
            }
            checkMapper.deleteById(existing.id);
        }
        if (!INSPECTING.equals(o.status)) {
            throw new BizException(422, "仅查验中可生成检查清单");
        }
        HandoverCheck check = new HandoverCheck();
        check.id = Ids.next("hc");
        check.handoverId = handoverId;
        check.checkedAt = TimeUtil.now();
        check.totalItems = 74;
        checkMapper.insert(check);
        for (HandoverChecklistTemplate.Item t : HandoverChecklistTemplate.items()) {
            HandoverCheckItem it = new HandoverCheckItem();
            it.id = Ids.next("hi");
            it.checkId = check.id;
            it.itemNo = t.no();
            it.itemGroup = t.group();
            it.itemType = t.group(); // 兼容列 item_type NOT NULL（V27），新单以 G01—G13 项类填充
            it.clauseNo = t.clause();
            it.itemName = t.name();
            it.requirement = t.requirement();
            it.important = t.important();
            it.result = "";
            itemMapper.insert(it);
        }
        return check;
    }

    public Map<String, Object> getChecklist(String handoverId) {
        HandoverCheck check = generateChecklist(handoverId);
        List<HandoverCheckItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<HandoverCheckItem>().eq(HandoverCheckItem::getCheckId, check.id)
                        .orderByAsc(HandoverCheckItem::getItemNo));
        Map<String, Object> out = new HashMap<>();
        out.put("check", check);
        out.put("items", items);
        return out;
    }

    /** 提交查验：74 项齐备校验 + 判定 + 1:1 整改清单（同一事务）。 */
    @Transactional
    public HandoverOrder submitChecklist(String handoverId, List<Map<String, Object>> submitted, Map<String, Object> cond) {
        HandoverOrder o = requireOrder(handoverId);
        if (!INSPECTING.equals(o.status)) {
            throw new BizException(422, "仅查验中可提交");
        }
        HandoverCheck check = generateChecklist(handoverId);
        List<HandoverCheckItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<HandoverCheckItem>().eq(HandoverCheckItem::getCheckId, check.id));
        if (items.size() != HandoverChecklistTemplate.items().size()) {
            throw new BizException(422, "检查清单数据异常（" + items.size() + "/"
                    + HandoverChecklistTemplate.items().size() + " 项），请重新进入查验生成");
        }
        Map<Integer, HandoverCheckItem> byNo = new HashMap<>();
        for (HandoverCheckItem it : items) byNo.put(it.itemNo, it);

        Map<Integer, Map<String, Object>> sub = new HashMap<>();
        for (Map<String, Object> s : submitted) {
            Object no = s.get("itemNo");
            if (no != null) sub.put(Integer.parseInt(String.valueOf(no)), s);
        }
        int pass = 0, fail = 0, na = 0, impFail = 0;
        List<HandoverCheckItem> fails = new ArrayList<>();
        for (HandoverCheckItem it : items) {
            Map<String, Object> s = sub.get(it.itemNo);
            String result = s == null ? null : str(s, "result");
            if (result == null || result.isBlank()) {
                throw new BizException(422, "第 " + it.itemNo + " 项未填结果");
            }
            it.result = result;
            it.measuredValue = s == null ? null : str(s, "measuredValue");
            it.failDesc = s == null ? null : str(s, "failDesc");
            it.naReason = s == null ? null : str(s, "naReason");
            it.naNote = s == null ? null : str(s, "naNote");
            it.photoFileIds = s == null ? null : str(s, "photoFileIds");
            if (FAIL.equals(result)) {
                if (blank(it.failDesc)) throw new BizException(422, "第 " + it.itemNo + " 项不合格须填描述");
                boolean needPhoto = Boolean.TRUE.equals(it.important) || HandoverChecklistTemplate.isTestItem(it.itemNo);
                if (needPhoto && blank(it.photoFileIds)) throw new BizException(422, "第 " + it.itemNo + " 项不合格须附照片");
                fail++;
                if (Boolean.TRUE.equals(it.important)) impFail++;
                fails.add(it);
            } else if (NA.equals(result)) {
                if (blank(it.naReason)) throw new BizException(422, "第 " + it.itemNo + " 项不适用须选原因码");
                na++;
            } else if (PASS.equals(result)) {
                if (HandoverChecklistTemplate.isTestItem(it.itemNo) && blank(it.measuredValue)) {
                    throw new BizException(422, "第 " + it.itemNo + " 项试验须填实测值");
                }
                pass++;
            } else {
                throw new BizException(422, "第 " + it.itemNo + " 项结果须 PASS/FAIL/NA");
            }
            itemMapper.updateById(it);
        }
        String conclusion = judge(impFail, fail - impFail, cond);
        check.passCount = pass;
        check.failCount = fail;
        check.naCount = na;
        check.importantFailCount = impFail;
        check.conclusion = conclusion;
        check.snapshotJson = snapshot(check, items);
        checkMapper.updateById(check);

        boolean rectify = RECTIFY.equals(conclusion) || DISQUALIFIED.equals(conclusion);
        if (rectify) {
            for (HandoverCheckItem f : fails) {
                HandoverRectification r = new HandoverRectification();
                r.id = Ids.next("hr");
                r.handoverId = handoverId;
                r.itemNo = f.itemNo;
                r.itemType = f.itemGroup;
                r.respParty = "安装单位";
                r.dueDate = LocalDate.now(TimeUtil.ZONE).plusDays(7).toString();
                r.source = "INSPECT";
                r.voided = false;
                r.beforePhotoFileId = f.photoFileIds;
                r.failDesc = f.failDesc;
                rectMapper.insert(r);
            }
        }
        // 条件流转抢占：并发双提交只有一方成功，另一方回滚其整改行
        UpdateWrapper<HandoverOrder> transition = new UpdateWrapper<>();
        transition.eq("id", handoverId).eq("status", INSPECTING)
                .set("status", rectify ? RECTIFYING : PENDING_CONFIRM);
        if (orderMapper.update(null, transition) != 1) {
            throw new BizException(422, "移交单状态已变更，请刷新后重试");
        }
        o.status = rectify ? RECTIFYING : PENDING_CONFIRM;
        return o;
    }

    /** 7.2/7.3 判定矩阵（5 路径）。 */
    public static String judge(int impFail, int genFail, Map<String, Object> cond) {
        if (impFail == 0 && genFail == 0) return QUALIFIED;
        if (impFail >= 1) return DISQUALIFIED;
        if (genFail > 8) return DISQUALIFIED;
        boolean conditional = cond != null
                && Boolean.TRUE.equals(cond.get("siteLimited"))
                && Boolean.TRUE.equals(cond.get("tripartiteAgreed"))
                && !blank(str(cond, "controlMeasures"));
        if (genFail >= 1 && genFail <= 3 && conditional) return CONDITIONAL;
        return RECTIFY;
    }

    /** 安装部逐条上传整改措施/后照片。 */
    @Transactional
    public HandoverRectification rectifyItem(String handoverId, String rectId, Map<String, Object> body) {
        return rectifyItem(handoverId, rectId, body, null);
    }

    @Transactional
    public HandoverRectification rectifyItem(String handoverId, String rectId, Map<String, Object> body, String actorEmpId) {
        HandoverOrder o = requireOrder(handoverId);
        if (!RECTIFYING.equals(o.status)) throw new BizException(422, "仅整改中可上传整改");
        HandoverRectification r = requireRect(handoverId, rectId);
        if (Boolean.TRUE.equals(r.voided)) throw new BizException(422, "整改项已作废");
        String measure = trimToNull(str(body, "rectMeasure"));
        String afterPhoto = trimToNull(str(body, "afterPhotoFileId"));
        if (measure == null) throw new BizException(422, "整改须填写整改措施");
        if (afterPhoto == null) throw new BizException(422, "整改须上传整改后照片");
        r.rectMeasure = measure;
        r.afterPhotoFileId = afterPhoto;
        r.rectifierName = actorName(actorEmpId, body, "rectifierName");
        r.rectifiedAt = TimeUtil.now();
        rectMapper.updateById(r);
        return r;
    }

    @Transactional
    public HandoverOrder recheckItem(String handoverId, String rectId, Map<String, Object> body) {
        return recheckItem(handoverId, rectId, body, null);
    }

    @Transactional
    public HandoverOrder recheckItem(String handoverId, String rectId, Map<String, Object> body, String actorEmpId) {
        HandoverOrder o = requireOrder(handoverId);
        if (!RECTIFYING.equals(o.status)) throw new BizException(422, "仅整改中可复验");
        HandoverRectification r = requireRect(handoverId, rectId);
        if (Boolean.TRUE.equals(r.voided)) throw new BizException(422, "整改项已作废");
        String result = str(body, "result");
        if (!PASS.equals(result) && !FAIL.equals(result)) throw new BizException(422, "复验结果须 PASS/FAIL");
        if (PASS.equals(result) && blank(r.afterPhotoFileId)) {
            throw new BizException(422, "整改项须上传整改后照片方可复验通过");
        }
        r.recheckResult = result;
        r.recheckerId = actorId(actorEmpId, body, "recheckerId");
        r.recheckerName = actorName(actorEmpId, body, "recheckerName");
        r.recheckedAt = TimeUtil.now();
        rectMapper.updateById(r);
        List<HandoverRectification> all = rectMapper.selectList(
                new LambdaQueryWrapper<HandoverRectification>().eq(HandoverRectification::getHandoverId, handoverId)
                        .eq(HandoverRectification::getVoided, false));
        boolean allPass = all != null && !all.isEmpty() && all.stream().allMatch(x -> PASS.equals(x.recheckResult));
        o.status = allPass ? PENDING_CONFIRM : RECTIFYING;
        orderMapper.updateById(o);
        return o;
    }

    /** ☆项置 NA 的维保部经理审批（写 handover_sign 节点 NA_APPROVE）。 */
    @Transactional
    public HandoverSign naApprove(String handoverId, Map<String, Object> body) {
        return naApprove(handoverId, body, null);
    }

    @Transactional
    public HandoverSign naApprove(String handoverId, Map<String, Object> body, String actorEmpId) {
        HandoverOrder o = requireOrder(handoverId);
        if (!INSPECTING.equals(o.status) && !RECTIFYING.equals(o.status) && !PENDING_CONFIRM.equals(o.status)) {
            throw new BizException(422, "当前状态不可审批 ☆项不适用");
        }
        HandoverCheck check = latestCheck(handoverId);
        if (check == null) throw new BizException(422, "尚无查验清单，无需审批");
        List<HandoverCheckItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<HandoverCheckItem>().eq(HandoverCheckItem::getCheckId, check.id));
        boolean importantNa = items != null && items.stream()
                .anyMatch(it -> Boolean.TRUE.equals(it.important) && NA.equals(it.result));
        if (!importantNa) throw new BizException(422, "当前无重要项置不适用，无需审批");
        if (hasNaApproval(handoverId, check.checkedAt)) {
            throw new BizException(422, "本次查验已完成 ☆项不适用审批");
        }
        HandoverSign s = new HandoverSign();
        s.id = Ids.next("hs");
        s.handoverId = handoverId;
        s.nodeType = "NA_APPROVE";
        s.actorId = actorId(actorEmpId, body, "approverId");
        s.actorName = actorName(actorEmpId, body, "approverName");
        s.action = "APPROVE";
        s.at = TimeUtil.now();
        signMapper.insert(s);
        return s;
    }

    private boolean hasNaApproval(String handoverId, LocalDateTime since) {
        LambdaQueryWrapper<HandoverSign> w = new LambdaQueryWrapper<HandoverSign>()
                .eq(HandoverSign::getHandoverId, handoverId).eq(HandoverSign::getNodeType, "NA_APPROVE")
                .eq(HandoverSign::getAction, "APPROVE");
        if (since != null) w.ge(HandoverSign::getAt, since);
        Long n = signMapper.selectCount(w);
        return n != null && n > 0;
    }

    public void assertArchivable(String handoverId) {
        HandoverCheck check = latestCheck(handoverId);
        if (check == null || blank(check.snapshotJson)) {
            throw new BizException(422, "归档前须完成并提交 74 项查验清单");
        }
        List<HandoverCheckItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<HandoverCheckItem>().eq(HandoverCheckItem::getCheckId, check.id));
        Set<Integer> remaining = new HashSet<>();
        for (HandoverChecklistTemplate.Item item : HandoverChecklistTemplate.items()) {
            remaining.add(item.no());
        }
        for (HandoverCheckItem item : items) {
            boolean validResult = PASS.equals(item.result) || FAIL.equals(item.result) || NA.equals(item.result);
            if (item.itemNo == null || !remaining.remove(item.itemNo) || !validResult) {
                throw new BizException(422, "查验清单项号或结果不完整，禁止归档");
            }
        }
        if (items.size() != HandoverChecklistTemplate.items().size() || !remaining.isEmpty()) {
            throw new BizException(422, "归档前须完成全部 74 项查验");
        }
        boolean importantNa = items.stream()
                .anyMatch(it -> Boolean.TRUE.equals(it.important) && NA.equals(it.result));
        if (importantNa && !hasNaApproval(handoverId, check.checkedAt)) {
            throw new BizException(422, "重要项置不适用须维保部经理审批");
        }
        List<HandoverRectification> rects = rectMapper.selectList(
                new LambdaQueryWrapper<HandoverRectification>().eq(HandoverRectification::getHandoverId, handoverId));
        if (rects != null) {
            for (HandoverRectification r : rects) {
                if (Boolean.TRUE.equals(r.voided)) continue;
                if (blank(r.afterPhotoFileId) || !PASS.equals(r.recheckResult)) {
                    throw new BizException(422, "整改项须上传整改后照片并复验通过，禁止归档");
                }
            }
        }
        List<HandoverSign> signs = new ArrayList<>(signMapper.selectList(
                new LambdaQueryWrapper<HandoverSign>().eq(HandoverSign::getHandoverId, handoverId)));
        // 同一节点以最后一次签字为准，允许误点拒签后重新通过，避免永久死锁。
        signs.sort(Comparator.comparing(s -> s.at == null ? LocalDateTime.MIN : s.at));
        Map<String, String> latest = new HashMap<>();
        for (HandoverSign sign : signs) latest.put(sign.nodeType, sign.action);
        for (String node : REQUIRED_SIGN_NODES) {
            String action = latest.get(node);
            if (action == null) throw new BizException(422, "归档前须完成各节点签字");
            if ("REJECT".equals(action)) throw new BizException(422, "存在拒签记录，禁止归档");
            if (!"APPROVE".equals(action)) throw new BizException(422, "存在未通过签字，禁止归档");
        }
    }

    /** 归档目录 + SHA-256：仅归档后生成，确认归档时以最终快照计算，避免提前固化空快照。 */
    @Transactional
    public List<HandoverArchive> archive(String handoverId) {
        HandoverOrder o = requireOrder(handoverId);
        List<HandoverArchive> existing = archiveMapper.selectList(
                new LambdaQueryWrapper<HandoverArchive>().eq(HandoverArchive::getHandoverId, handoverId)
                        .orderByAsc(HandoverArchive::getSeq));
        if (!ARCHIVED.equals(o.status)) {
            return existing; // 未归档不生成/不刷新
        }
        HandoverCheck check = latestCheck(handoverId);
        if (check == null || blank(check.snapshotJson)) return existing;
        String[][] entries = {
                {"01", "CHECKLIST", "电梯安装移交维保检查清单.pdf"},
                {"02", "RECTIFICATION", "不合格项整改清单.pdf"},
                {"03", "DOCS", "移交资料 D1—D20"},
                {"04", "PHOTOS", "逐项照片+定角照片"},
                {"05", "CONFIRMATION", "交接确认单"},
                {"06", "FIRST_ORDER", "首保工单关联记录"},
                {"07", "PENDING_DOCS", "待补件清单"}
        };
        if (!existing.isEmpty()) {
            Map<String, String> expected = new HashMap<>();
            for (String[] e : entries) {
                expected.put(e[1], sha256(handoverId + "/" + e[0] + "/" + check.snapshotJson));
            }
            for (HandoverArchive a : existing) {
                String sha = expected.get(a.category);
                if (sha != null && !sha.equals(a.sha256)) {
                    a.sha256 = sha;
                    a.archivedAt = TimeUtil.now();
                    archiveMapper.updateById(a);
                }
            }
            return existing;
        }
        List<HandoverArchive> out = new ArrayList<>();
        int seq = 1;
        for (String[] e : entries) {
            HandoverArchive a = new HandoverArchive();
            a.id = Ids.next("ha");
            a.handoverId = handoverId;
            a.category = e[1];
            a.seq = seq++;
            a.sha256 = sha256(handoverId + "/" + e[0] + "/" + check.snapshotJson);
            a.archivedAt = TimeUtil.now();
            archiveMapper.insert(a);
            out.add(a);
        }
        return out;
    }

    /** 一梯一档：按电梯 id 取其最近移交单的归档目录（电梯档案抽屉用）。 */
    public List<HandoverArchive> archiveByElevator(String elevatorId) {
        List<HandoverOrder> orders = orderMapper.selectList(
                new LambdaQueryWrapper<HandoverOrder>().eq(HandoverOrder::getElevatorId, elevatorId)
                        .orderByDesc(HandoverOrder::getCreatedAt));
        if (orders.isEmpty()) {
            return new ArrayList<>();
        }
        return archive(orders.get(0).id);
    }

    private HandoverCheck latestCheck(String handoverId) {
        List<HandoverCheck> checks = checkMapper.selectList(
                new LambdaQueryWrapper<HandoverCheck>().eq(HandoverCheck::getHandoverId, handoverId)
                        .orderByDesc(HandoverCheck::getCheckedAt));
        return checks.isEmpty() ? null : checks.get(0);
    }

    private HandoverRectification requireRect(String handoverId, String rectId) {
        HandoverRectification r = rectMapper.selectById(rectId);
        if (r == null || !handoverId.equals(r.handoverId)) throw new BizException(404, "整改记录不存在");
        return r;
    }

    private HandoverOrder requireOrder(String id) {
        HandoverOrder o = orderMapper.selectById(id);
        if (o == null) throw new BizException(404, "移交单不存在");
        return o;
    }

    private static String snapshot(HandoverCheck c, List<HandoverCheckItem> items) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"conclusion\":\"").append(c.conclusion).append("\",\"items\":[");
        for (HandoverCheckItem it : items) {
            sb.append("{\"no\":").append(it.itemNo).append(",\"result\":\"").append(it.result).append("\"},");
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String actorId(String actorEmpId, Map<String, Object> body, String fallbackField) {
        Employee actor = actor(actorEmpId);
        return actor == null ? trimToNull(str(body, fallbackField)) : actor.id;
    }

    private String actorName(String actorEmpId, Map<String, Object> body, String fallbackField) {
        Employee actor = actor(actorEmpId);
        return actor == null ? trimToNull(str(body, fallbackField)) : actor.name;
    }

    private Employee actor(String actorEmpId) {
        if (actorEmpId == null || actorEmpId.isBlank() || employeeMapper == null) return null;
        return employeeMapper.selectById(actorEmpId);
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static String str(Map<String, Object> m, String k) {
        Object v = m == null ? null : m.get(k);
        return v == null ? null : String.valueOf(v);
    }
}