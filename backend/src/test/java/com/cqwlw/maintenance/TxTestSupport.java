package com.cqwlw.maintenance;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.cqwlw.maintenance.entity.WorkOrder;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.atomic.AtomicBoolean;

/** 测试用无操作事务模板：mock mapper 场景下签退落库直接同步执行 */
public final class TxTestSupport {

    private TxTestSupport() {
    }

    /** LambdaUpdateWrapper 依赖列缓存；未初始化的测试类先调本方法（重复调用幂等）。 */
    public static void initWorkOrderTableInfo() {
        if (TableInfoHelper.getTableInfo(WorkOrder.class) == null) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), WorkOrder.class);
        }
    }

    public static TransactionTemplate noopTx() {
        return new TransactionTemplate(new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
            }

            @Override
            public void rollback(TransactionStatus status) {
            }
        });
    }

    public static final class CapturingTx {
        public final TransactionTemplate template = new TransactionTemplate(new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
                committed = true;
            }

            @Override
            public void rollback(TransactionStatus status) {
                rolledBack = true;
            }
        });
        public boolean committed;
        public boolean rolledBack;
    }

    public static CapturingTx capturingTx() {
        return new CapturingTx();
    }

    public static final class TxProbe implements PlatformTransactionManager {
        public final AtomicBoolean committed = new AtomicBoolean();
        public final AtomicBoolean rolledBack = new AtomicBoolean();

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
            committed.set(true);
        }

        @Override
        public void rollback(TransactionStatus status) {
            rolledBack.set(true);
        }
    }

    public static <T> T transactionalProxy(T target, PlatformTransactionManager transactionManager) {
        ProxyFactory factory = new ProxyFactory(target);
        factory.setProxyTargetClass(true);
        factory.addAdvice(new TransactionInterceptor(transactionManager, new AnnotationTransactionAttributeSource()));
        @SuppressWarnings("unchecked")
        T proxy = (T) factory.getProxy();
        return proxy;
    }
}
