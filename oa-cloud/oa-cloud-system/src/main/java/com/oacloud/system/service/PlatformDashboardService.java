package com.oacloud.system.service;

import com.oacloud.system.dto.PlatformDashboardResponse;

public interface PlatformDashboardService {

    PlatformDashboardResponse getDashboard(int days);
}
