package com.course.pdfmanager.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.course.pdfmanager.common.PageResult;
import com.course.pdfmanager.dao.OperationLogMapper;
import com.course.pdfmanager.dao.UserMapper;
import com.course.pdfmanager.entity.OperationLog;
import com.course.pdfmanager.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 操作日志：只写不删，仅提供查询。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LogService {

    private final OperationLogMapper operationLogMapper;
    private final UserMapper userMapper;

    public void record(Integer userId, String action, String detail, String ip) {
        if (userId == null) {
            return;
        }
        try {
            OperationLog logEntity = new OperationLog();
            logEntity.setUserId(userId);
            logEntity.setAction(action);
            logEntity.setDetail(detail);
            logEntity.setIp(StringUtils.hasText(ip) ? ip : "-");
            logEntity.setTime(LocalDateTime.now());
            operationLogMapper.insert(logEntity);
        } catch (Exception e) {
            log.warn("写入操作日志失败: action={}, userId={}", action, userId, e);
        }
    }

    public PageResult<Map<String, Object>> page(int page, int size, String action, Integer userId) {
        return page(page, size, action, userId, null, null);
    }

    public PageResult<Map<String, Object>> page(int page, int size, String action, Integer userId,
                                                String startTime, String endTime) {
        QueryWrapper<OperationLog> qw = new QueryWrapper<>();
        if (StringUtils.hasText(action)) {
            qw.eq("action", action);
        }
        if (userId != null) {
            qw.eq("user_id", userId);
        }
        LocalDateTime start = parseTime(startTime, false);
        LocalDateTime end = parseTime(endTime, true);
        if (start != null) {
            qw.ge("time", start);
        }
        if (end != null) {
            qw.le("time", end);
        }
        qw.orderByDesc("time");
        Page<OperationLog> p = operationLogMapper.selectPage(new Page<>(page, size), qw);

        Map<Integer, String> names = new HashMap<>();
        List<Integer> ids = new ArrayList<>();
        for (OperationLog item : p.getRecords()) {
            ids.add(item.getUserId());
        }
        if (!ids.isEmpty()) {
            for (User user : userMapper.selectList(new QueryWrapper<User>().in("user_id", ids))) {
                names.put(user.getUserId(), StringUtils.hasText(user.getRealName())
                        ? user.getRealName() : user.getUserName());
            }
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (OperationLog item : p.getRecords()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("logId", item.getLogId());
            row.put("userId", item.getUserId());
            row.put("userName", names.getOrDefault(item.getUserId(), "用户" + item.getUserId()));
            row.put("action", item.getAction());
            row.put("detail", item.getDetail());
            row.put("ip", item.getIp());
            row.put("time", item.getTime());
            rows.add(row);
        }
        return PageResult.of(p.getTotal(), page, size, rows);
    }

    public List<Map<String, Object>> actionStats() {
        List<OperationLog> logs = operationLogMapper.selectList(new QueryWrapper<>());
        Map<String, Long> counts = new HashMap<>();
        for (OperationLog item : logs) {
            counts.merge(item.getAction() == null ? "UNKNOWN" : item.getAction(), 1L, Long::sum);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        counts.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(entry -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("action", entry.getKey());
                    row.put("count", entry.getValue());
                    rows.add(row);
                });
        return rows;
    }

    public byte[] exportCsv(String action, Integer userId, String startTime, String endTime) {
        PageResult<Map<String, Object>> result = page(1, 10000, action, userId, startTime, endTime);
        StringBuilder csv = new StringBuilder("\uFEFF日志ID,用户ID,用户,动作,详情,IP,时间\n");
        for (Map<String, Object> row : result.getList()) {
            csv.append(csvCell(row.get("logId"))).append(',')
                    .append(csvCell(row.get("userId"))).append(',')
                    .append(csvCell(row.get("userName"))).append(',')
                    .append(csvCell(row.get("action"))).append(',')
                    .append(csvCell(row.get("detail"))).append(',')
                    .append(csvCell(row.get("ip"))).append(',')
                    .append(csvCell(row.get("time"))).append('\n');
        }
        return csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private String csvCell(Object value) {
        String text = value == null ? "" : String.valueOf(value);
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }

    private LocalDateTime parseTime(String value, boolean endOfDay) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String s = value.trim().replace('T', ' ');
        try {
            if (s.length() == 10) {
                return LocalDateTime.parse(s + (endOfDay ? " 23:59:59" : " 00:00:00"),
                        java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            }
            if (s.length() == 16) {
                return LocalDateTime.parse(s + (endOfDay ? ":59" : ":00"),
                        java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            }
            return LocalDateTime.parse(s, java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        } catch (Exception e) {
            return null;
        }
    }
}
