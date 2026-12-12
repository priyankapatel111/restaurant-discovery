package com.biteexpress.api.tenant.impl;

import com.biteexpress.api.model.RestaurantDocument;
import com.biteexpress.api.tenant.TenantContextProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class DefaultTenantContextProviderImpl implements TenantContextProvider {
    private final String defaultTenantId;

    public DefaultTenantContextProviderImpl(
            @Value("${app.default-tenant-id:" + RestaurantDocument.DEFAULT_TENANT_ID + "}") String defaultTenantId) {
        this.defaultTenantId = (defaultTenantId == null || defaultTenantId.isBlank())
                ? RestaurantDocument.DEFAULT_TENANT_ID
                : defaultTenantId.trim();
    }

    @Override
    public String currentTenantId() {
        // TODO: Resolve tenantId from the authenticated security context / JWT claims in production.
        return defaultTenantId;
    }
}
