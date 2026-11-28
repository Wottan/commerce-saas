package com.commercesaas.tenancy;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.commercesaas.tenancy.TenancyModels.*;

@Service
class TenancyService {
    private final TenancyRepository repository;

    TenancyService(TenancyRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Page<TenantContext> tenants(UUID actor, UUID after, int limit) {
        repository.begin(actor);
        return page(repository.tenants(after, limit + 1), limit, item -> item.tenant().id());
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public TenantContext context(UUID actor, UUID tenant) {
        return scope(actor, tenant, false);
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Page<Store> stores(UUID actor, UUID tenant, UUID after, int limit) {
        scope(actor, tenant, false);
        return page(repository.stores(tenant, after, limit + 1), limit, Store::id);
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Store store(UUID actor, UUID tenant, UUID store) {
        scope(actor, tenant, false);
        return repository.store(tenant, store).orElseThrow(TenancyFailure::notFound);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Store createStore(UUID actor, UUID tenant, StoreInput input) {
        scope(actor, tenant, true);
        try {
            return repository.createStore(tenant, input);
        } catch (DuplicateKeyException error) {
            throw TenancyFailure.conflict("STORE_CODE_CONFLICT");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Store replaceStore(UUID actor, UUID tenant, UUID store, StoreInput input) {
        scope(actor, tenant, true);
        try {
            return repository.replaceStore(tenant, store, input);
        } catch (DuplicateKeyException error) {
            throw TenancyFailure.conflict("STORE_CODE_CONFLICT");
        }
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Page<Membership> memberships(UUID actor, UUID tenant, UUID after, int limit) {
        requireAdmin(scope(actor, tenant, false));
        return page(repository.memberships(tenant, after, limit + 1), limit, Membership::userId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Membership assign(UUID actor, UUID tenant, UUID user, Role role) {
        requireAdmin(scope(actor, tenant, false));
        repository.assign(tenant, user, role);
        return new Membership(user, role, MembershipStatus.ACTIVE);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void revoke(UUID actor, UUID tenant, UUID user) {
        requireAdmin(scope(actor, tenant, false));
        repository.revoke(tenant, user);
    }

    private TenantContext scope(UUID actor, UUID tenant, boolean write) {
        repository.begin(actor);
        var context = repository.resolve(tenant).orElseThrow(TenancyFailure::notFound);
        repository.scope(tenant);
        if (write) {
            requireAdmin(context);
            repository.lock(tenant);
            context = repository.resolve(tenant).orElseThrow(TenancyFailure::notFound);
            requireAdmin(context);
        }
        return context;
    }

    private static void requireAdmin(TenantContext context) {
        if (context.role() != Role.ADMIN) {
            throw TenancyFailure.forbidden();
        }
    }

    private static <T> Page<T> page(List<T> rows, int limit, Function<T, UUID> identifier) {
        if (rows.size() <= limit) {
            return new Page<>(List.copyOf(rows), null);
        }
        return new Page<>(List.copyOf(rows.subList(0, limit)), identifier.apply(rows.get(limit - 1)));
    }
}
