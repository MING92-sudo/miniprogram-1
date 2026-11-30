package com.cqwlw.maintenance;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;

import java.util.Arrays;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** 员工查询 stub：按 wrapper 内的参数值（platformId/姓名）精确匹配，模拟真实 SQL 过滤，供按平台人员 ID 取签名/手机号的链路测试。 */
final class EmployeeStubs {

    static {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Employee.class);
    }

    private EmployeeStubs() {
    }

    static void byWrapperMatch(EmployeeMapper mapper, Employee... employees) {
        List<Employee> all = Arrays.asList(employees);
        when(mapper.selectList(any())).thenAnswer(inv -> {
            Object w = inv.getArgument(0);
            if (!(w instanceof LambdaQueryWrapper<?> wrapper)) {
                return all;
            }
            wrapper.getSqlSegment(); // 参数值惰性注册，先强制渲染
            List<Object> vals = List.copyOf(wrapper.getParamNameValuePairs().values());
            if (vals.isEmpty()) {
                return all;
            }
            return all.stream()
                    .filter(e -> vals.contains(e.platformId) || vals.contains(e.name))
                    .toList();
        });
    }
}
