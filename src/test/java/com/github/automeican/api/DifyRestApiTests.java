package com.github.automeican.api;

import com.github.automeican.common.HttpReturnEnums;
import com.github.automeican.common.JsonResult;
import com.github.automeican.common.DishRecommender;
import com.github.automeican.dao.entity.MeicanAccount;
import com.github.automeican.dao.entity.MeicanAccountDishCheck;
import com.github.automeican.dao.service.IMeicanAccountDishCheckService;
import com.github.automeican.dao.service.IMeicanAccountService;
import com.github.automeican.dao.service.IMeicanBookingService;
import com.github.automeican.remote.MeicanClient;
import com.github.automeican.service.MeicanAccountManagerService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DifyRestApiTests {

    @Mock
    private IMeicanBookingService meicanBookingService;
    @Mock
    private IMeicanAccountService meicanAccountService;
    @Mock
    private IMeicanAccountDishCheckService meicanAccountDishCheckService;
    @Mock
    private MeicanClient meicanClient;
    @Mock
    private MeicanAccountManagerService meicanAccountManagerService;
    @Mock
    private DishRecommender dishRecommender;

    @Test
    void getAccountReturnsOnlyCredentialStatus() {
        DifyRestApi api = api();
        when(meicanAccountService.getOne(any())).thenReturn(MeicanAccount.builder()
                .accountName("alice")
                .accountPassword("secret")
                .accountCookie("remember=abc")
                .build());

        JsonResult<DifyRestApi.DifyAccountInfo> result = api.getAccount("alice", null);

        assertThat(result.getCode()).isEqualTo(HttpReturnEnums.Success.value());
        assertThat(result.getData().getAccountName()).isEqualTo("alice");
        assertThat(result.getData().isHasPassword()).isTrue();
        assertThat(result.getData().isHasCookie()).isTrue();
    }

    @Test
    void updateAutoEatConfigPreservesOmittedOptionalFields() {
        DifyRestApi api = api();
        when(meicanAccountService.getOne(any())).thenReturn(MeicanAccount.builder()
                .accountName("alice")
                .build());
        when(meicanAccountDishCheckService.getOne(any())).thenReturn(MeicanAccountDishCheck.builder()
                .accountName("alice")
                .expireDate("2026-05-01")
                .noOrderDishes("肥肠")
                .likes("辣")
                .restrictions("香菜")
                .build());
        when(meicanAccountDishCheckService.saveOrUpdate(any())).thenReturn(true);

        DifyRestApi.DifyAutoEatConfigRequest request = new DifyRestApi.DifyAutoEatConfigRequest();
        request.setExpireDate("2026-05-31");
        JsonResult<Boolean> result = api.updateAutoEatConfig("alice", null, request);

        ArgumentCaptor<MeicanAccountDishCheck> captor = ArgumentCaptor.forClass(MeicanAccountDishCheck.class);
        verify(meicanAccountDishCheckService).saveOrUpdate(captor.capture());
        MeicanAccountDishCheck saved = captor.getValue();
        assertThat(result.getData()).isTrue();
        assertThat(saved.getExpireDate()).isEqualTo("2026-05-31");
        assertThat(saved.getNoOrderDishes()).isEqualTo("肥肠");
        assertThat(saved.getLikes()).isEqualTo("辣");
        assertThat(saved.getRestrictions()).isEqualTo("香菜");
    }

    @Test
    void addOrderRejectsBlankDishName() {
        DifyRestApi api = api();
        JsonResult<Boolean> result = api.addOrder("alice", null, new DifyRestApi.DifyOrderRequest());

        assertThat(result.getCode()).isEqualTo(HttpReturnEnums.ParaError.value());
        assertThat(result.getData()).isFalse();
        verify(meicanBookingService, never()).save(any());
    }

    private DifyRestApi api() {
        return new DifyRestApi(
                meicanBookingService,
                meicanAccountService,
                meicanAccountDishCheckService,
                meicanClient,
                meicanAccountManagerService,
                dishRecommender
        );
    }
}
