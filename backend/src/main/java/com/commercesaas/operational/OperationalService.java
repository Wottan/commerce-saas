package com.commercesaas.operational;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.commercesaas.operational.OperationalModels.*;

@Service
class OperationalService {
    private final OperationalRepository repository;

    OperationalService(OperationalRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Access access(Scope scope) {
        repository.useScope(scope);
        return new Access(scope.store(), repository.effectiveRole(scope));
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public AssignmentView assignment(Scope scope, UUID target) {
        repository.useScope(scope);
        return repository.assignment(scope, target);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void change(Scope scope, UUID target, String etag, Command command) {
        repository.useScope(scope);
        repository.change(scope, target, etag, command);
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Page<ActiveAssignment> assignments(Scope scope, UUID after, int limit) {
        repository.useScope(scope);
        return page(repository.assignments(scope, after, limit + 1), limit, OperationalInputs::assignmentCursor);
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Page<AuditEvent> audit(Scope scope, AuditPosition after, int limit) {
        repository.useScope(scope);
        return page(repository.audit(scope, after, limit + 1), limit, OperationalInputs::auditCursor);
    }

    private static <T> Page<T> page(List<T> rows, int limit, Function<T, String> cursor) {
        if (rows.size() <= limit) {
            return new Page<>(List.copyOf(rows), null);
        }
        return new Page<>(List.copyOf(rows.subList(0, limit)), cursor.apply(rows.get(limit - 1)));
    }
}