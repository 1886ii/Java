package org.example.trai.service;

import jakarta.annotation.Resource;
import org.example.trai.entity.DTO.TaskPublishDTO;
import org.example.trai.entity.PO.TaskPO;
import org.example.trai.entity.VO.TaskPublishVO;
import org.example.trai.entity.VO.TaskVO;
import org.example.trai.mapper.TaskMapper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class TaskService {

    @Resource private TaskMapper taskMapper;
    @Resource private ObjectMapper objectMapper;   // Jackson 3：tools.jackson.databind.ObjectMapper

    /** 发布：mode=all 发给该管理员关联的全部学生（禁用不发），mode=one 只发给指定学生 */
    public TaskPublishVO publish(Long adminId, TaskPublishDTO dto) {
        // 日期解析失败一律回落今天，不让脏参数炸接口
        LocalDate date;
        try {
            date = StringUtils.hasLength(dto.getDate()) ? LocalDate.parse(dto.getDate()) : LocalDate.now();
        } catch (Exception e) {
            date = LocalDate.now();
        }
        LocalDateTime taskTime = date.atStartOfDay();

        String optJson;
        try {
            optJson = objectMapper.writeValueAsString(dto.getOpt() == null ? Map.of() : dto.getOpt());
        } catch (JacksonException e) {
            return null;
        }

        List<Long> targets;
        if ("all".equals(dto.getMode())) {
            targets = taskMapper.queryUserIdsByAdmin(adminId);
        } else {
            // mode=one：必须是自己关联的学生，别人的学生不许发
            if (dto.getUserId() == null || taskMapper.countUserByAdmin(dto.getUserId(), adminId) == 0) return null;
            targets = List.of(dto.getUserId());
        }
        if (targets.isEmpty()) return null;

        // 一人一行整包覆盖；published=人数（不按 upsert rows 计数：冲突时 rows=2 会虚报）
        for (Long uid : targets) {
            TaskPO po = new TaskPO();
            po.setAdminId(adminId);
            po.setUserId(uid);
            po.setOpt(optJson);
            po.setTaskTime(taskTime);
            taskMapper.upsert(po);
        }
        TaskPublishVO vo = new TaskPublishVO();
        vo.setDate(date.toString());
        vo.setPublished(targets.size());
        return vo;
    }

    /** 学生端：今天的任务（没有则返回 null，Controller 转 fail，前端回落本地演示） */
    public TaskVO today(Long userId) {
        return voOf(taskMapper.queryByUserAndDay(userId, LocalDate.now().atStartOfDay()));
    }

    /** 学生端：任务详情（只能看自己的） */
    public TaskVO detail(Long userId, Long id) {
        TaskPO po = taskMapper.queryById(id);
        if (po == null || !userId.equals(po.getUserId())) return null;
        return voOf(po);
    }

    /** opt JSON → items（LinkedHashMap 保序；解析失败给空列表不炸页面） */
    private TaskVO voOf(TaskPO po) {
        if (po == null) return null;
        TaskVO vo = new TaskVO();
        vo.setId(po.getId());
        vo.setTaskTime(po.getTaskTime() == null ? "" : po.getTaskTime().toLocalDate().toString());
        Integer finished = taskMapper.queryFinishedCount(po.getId());
        vo.setFinishedCount(finished == null ? 0 : finished);

        Map<String, Object> opt;
        try {
            opt = objectMapper.readValue(po.getOpt(), new TypeReference<Map<String, Object>>() {});
        } catch (JacksonException e) {
            opt = Map.of();
        }

        // opt.values() 是 Collection<Object>（每个值其实是 JSON 对象）。
        // 不能 new ArrayList<>(opt.values())：推断成 ArrayList<Object>，与 List<Map<String,Object>> 不兼容。
        List<Map<String, Object>> items = new ArrayList<>();
        if (opt != null) {
            for (Object v : opt.values()) {
                if (v instanceof Map<?, ?>) {
                    items.add(objectMapper.convertValue(v, new TypeReference<Map<String, Object>>() {}));
                }
            }
        }
        vo.setItems(items);
        return vo;
    }
}
