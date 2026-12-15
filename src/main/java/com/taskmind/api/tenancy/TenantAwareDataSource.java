package com.taskmind.api.tenancy;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Leva a organização em vigor ({@link TenantContext}) ao PostgreSQL, para as políticas de Row-Level Security
 * (migração {@code V4}) valerem.
 *
 * <p>Antes de cada comando, confere se a conexão já está na organização em vigor; se não, troca numa ida só: com
 * organização, papel {@value #TENANT_ROLE} e {@code taskmind.organization} igual a ela; sem organização, volta ao
 * usuário de login. É por comando, e não ao pegar a conexão, porque a transação costuma começar antes de o escopo da
 * organização abrir (a autorização roda na mesma transação). Num rollback a troca pode ter sido desfeita junto, então
 * a próxima instrução confere de novo.
 */
public final class TenantAwareDataSource extends DelegatingDataSource {

    /** Papel sem posse das tabelas, sujeito às políticas. */
    public static final String TENANT_ROLE = "taskmind_tenant";

    private static final String APPLY =
            "SELECT set_config('role', ?, false), set_config('taskmind.organization', ?, false)";
    private static final Object UNKNOWN = new Object();
    private static final Object NONE = new Object();

    public TenantAwareDataSource(DataSource target) {
        super(target);
    }

    @Override
    public Connection getConnection() throws SQLException {
        return wrap(obtainTargetDataSource().getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return wrap(obtainTargetDataSource().getConnection(username, password));
    }

    private static Connection wrap(Connection connection) {
        return (Connection) Proxy.newProxyInstance(TenantAwareDataSource.class.getClassLoader(),
                new Class<?>[] {Connection.class}, new Handler(connection));
    }

    /** Organização em vigor nesta thread, ou {@link #NONE}. */
    private static Object desired() {
        TenantContext.Current current = TenantContext.current();
        return current == null ? NONE : current.organizationId();
    }

    private static final class Handler implements InvocationHandler {
        private final Connection target;
        private Object applied = UNKNOWN;

        Handler(Connection target) {
            this.target = target;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            if ("equals".equals(name)) {
                return proxy == args[0];
            } else if ("hashCode".equals(name)) {
                return System.identityHashCode(proxy);
            } else if (name.startsWith("prepare") || "createStatement".equals(name)) {
                apply();
            } else if ("rollback".equals(name)) {
                applied = UNKNOWN; // a troca feita dentro da transação foi desfeita junto
            }
            try {
                return method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }

        private void apply() throws SQLException {
            Object want = desired();
            if (Objects.equals(want, applied)) {
                return;
            }
            try (PreparedStatement statement = target.prepareStatement(APPLY)) {
                statement.setString(1, want == NONE ? "none" : TENANT_ROLE);
                statement.setString(2, want == NONE ? "" : ((UUID) want).toString());
                statement.execute();
            }
            applied = want;
        }
    }
}
