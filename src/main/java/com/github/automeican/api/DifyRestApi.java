package com.github.automeican.api;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.automeican.common.DishRecommender;
import com.github.automeican.common.HttpReturnEnums;
import com.github.automeican.common.JsonResult;
import com.github.automeican.common.TaskStatus;
import com.github.automeican.dao.entity.MeicanAccount;
import com.github.automeican.dao.entity.MeicanAccountDishCheck;
import com.github.automeican.dao.entity.MeicanBooking;
import com.github.automeican.dao.service.IMeicanAccountDishCheckService;
import com.github.automeican.dao.service.IMeicanAccountService;
import com.github.automeican.dao.service.IMeicanBookingService;
import com.github.automeican.dto.AiDishResult;
import com.github.automeican.dto.DishesResponse;
import com.github.automeican.dto.UserPreference;
import com.github.automeican.remote.MeicanClient;
import com.github.automeican.service.MeicanAccountManagerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

@Slf4j
@Tag(name = "Dify 接入", description = "供 Dify Custom Tool / HTTP Request 调用的收窄接口")
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/dify")
public class DifyRestApi {

    private final IMeicanBookingService meicanBookingService;
    private final IMeicanAccountService meicanAccountService;
    private final IMeicanAccountDishCheckService meicanAccountDishCheckService;
    private final MeicanClient meicanClient;
    private final MeicanAccountManagerService meicanAccountManagerService;
    private final DishRecommender dishRecommender;

    @Operation(summary = "查询指定日期的美餐菜品")
    @GetMapping("/dishes")
    public JsonResult<List<DishesResponse>> listDishes(
            @RequestHeader(value = "X-Meican-Account", required = false) String accountHeader,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam(required = false) String date) {
        String account = resolveAccount(accountHeader, authorization);
        return JsonResult.get(meicanClient.currentDishList(account, normalizeDate(date)));
    }

    @Operation(summary = "预订菜品；如果日期是今天会立即执行下单")
    @PostMapping("/orders")
    public JsonResult<Boolean> addOrder(
            @RequestHeader(value = "X-Meican-Account", required = false) String accountHeader,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody DifyOrderRequest request) {
        String account = resolveAccount(accountHeader, authorization);
        String orderDate = normalizeDate(request == null ? null : request.getDate());
        String orderDish = firstText(
                request == null ? null : request.getDishName(),
                request == null ? null : request.getOrderDish()
        );
        if (!StringUtils.hasText(orderDish)) {
            return JsonResult.get(HttpReturnEnums.ParaError, false, "缺少 dishName");
        }

        meicanBookingService.remove(Wrappers.<MeicanBooking>lambdaQuery()
                .eq(MeicanBooking::getAccountName, account)
                .eq(MeicanBooking::getOrderDate, orderDate)
        );
        MeicanBooking booking = MeicanBooking.builder()
                .accountName(account)
                .orderDate(orderDate)
                .orderDish(orderDish)
                .orderStatus(TaskStatus.INIT.name())
                .createDate(new Date())
                .updateDate(new Date())
                .build();
        boolean saved = meicanBookingService.save(booking);
        if (orderDate.equals(LocalDate.now().toString())) {
            try {
                meicanClient.executeTask(booking);
                booking.setOrderStatus(TaskStatus.SUCCESS.name());
                booking.setUpdateDate(new Date());
                meicanBookingService.updateById(booking);
            } catch (Exception e) {
                log.error("Dify addOrder execute error", e);
                booking.setOrderStatus(TaskStatus.FAIL.name());
                booking.setUpdateDate(new Date());
                booking.setErrorMsg(e.getMessage());
                meicanBookingService.updateById(booking);
                return JsonResult.get(HttpReturnEnums.SystemError, false, e.getMessage());
            }
        }
        return JsonResult.get(saved);
    }

    @Operation(summary = "取消指定日期的预订")
    @PostMapping("/orders/cancel")
    public JsonResult<Boolean> cancelOrder(
            @RequestHeader(value = "X-Meican-Account", required = false) String accountHeader,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody DifyDateRequest request) {
        String account = resolveAccount(accountHeader, authorization);
        String orderDate = normalizeDate(request == null ? null : request.getDate());
        MeicanBooking booking = meicanBookingService.getOne(Wrappers.<MeicanBooking>lambdaQuery()
                .eq(MeicanBooking::getAccountName, account)
                .eq(MeicanBooking::getOrderDate, orderDate)
                .last("LIMIT 1")
        );
        if (booking != null) {
            meicanBookingService.removeById(booking.getUid());
        }
        return JsonResult.get(true);
    }

    @Operation(summary = "查询最近点餐记录")
    @GetMapping("/orders/recent")
    public JsonResult<List<MeicanBooking>> recentOrders(
            @RequestHeader(value = "X-Meican-Account", required = false) String accountHeader,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam(required = false, defaultValue = "7") int days) {
        if (days < 1 || days > 90) {
            return JsonResult.get(HttpReturnEnums.ParaError, null, "days 必须在 1 到 90 之间");
        }
        String account = resolveAccount(accountHeader, authorization);
        String sinceDate = LocalDate.now().minusDays(days).toString();
        return JsonResult.get(meicanBookingService.list(Wrappers.<MeicanBooking>lambdaQuery()
                .eq(MeicanBooking::getAccountName, account)
                .ge(MeicanBooking::getOrderDate, sinceDate)
                .orderByDesc(MeicanBooking::getOrderDate)));
    }

    @Operation(summary = "获取当前账号信息，不返回密码和 Cookie 明文")
    @GetMapping("/account")
    public JsonResult<DifyAccountInfo> getAccount(
            @RequestHeader(value = "X-Meican-Account", required = false) String accountHeader,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        String account = resolveAccount(accountHeader, authorization);
        MeicanAccount meicanAccount = meicanAccountService.getOne(Wrappers.<MeicanAccount>lambdaQuery()
                .eq(MeicanAccount::getAccountName, account)
                .last("LIMIT 1"));
        if (meicanAccount == null) {
            return JsonResult.get(HttpReturnEnums.SystemError, null, "账号不存在");
        }
        DifyAccountInfo info = new DifyAccountInfo();
        info.setAccountName(meicanAccount.getAccountName());
        info.setHasPassword(StringUtils.hasText(meicanAccount.getAccountPassword()));
        info.setHasCookie(StringUtils.hasText(meicanAccount.getAccountCookie()));
        return JsonResult.get(info);
    }

    @Operation(summary = "更新当前账号密码并验证美餐登录")
    @PutMapping("/account/password")
    public JsonResult<Boolean> updateAccountPassword(
            @RequestHeader(value = "X-Meican-Account", required = false) String accountHeader,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody DifyPasswordRequest request) {
        String account = resolveAccount(accountHeader, authorization);
        if (request == null || !StringUtils.hasText(request.getPassword())) {
            return JsonResult.get(HttpReturnEnums.ParaError, false, "缺少 password");
        }
        try {
            meicanAccountManagerService.saveAndAuth(MeicanAccount.builder()
                    .accountName(account)
                    .accountPassword(request.getPassword())
                    .build());
            return JsonResult.get(true);
        } catch (Exception e) {
            return JsonResult.get(HttpReturnEnums.SystemError, false, e.getMessage());
        }
    }

    @Operation(summary = "获取自动点餐配置")
    @GetMapping("/auto-eat-config")
    public JsonResult<MeicanAccountDishCheck> getAutoEatConfig(
            @RequestHeader(value = "X-Meican-Account", required = false) String accountHeader,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        String account = resolveAccount(accountHeader, authorization);
        return JsonResult.get(meicanAccountDishCheckService.getOne(Wrappers.<MeicanAccountDishCheck>lambdaQuery()
                .eq(MeicanAccountDishCheck::getAccountName, account)
                .last("LIMIT 1")));
    }

    @Operation(summary = "更新自动点餐配置")
    @PutMapping("/auto-eat-config")
    public JsonResult<Boolean> updateAutoEatConfig(
            @RequestHeader(value = "X-Meican-Account", required = false) String accountHeader,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody DifyAutoEatConfigRequest request) {
        String account = resolveAccount(accountHeader, authorization);
        if (request == null || !StringUtils.hasText(request.getExpireDate())) {
            return JsonResult.get(HttpReturnEnums.ParaError, false, "缺少 expireDate");
        }
        MeicanAccount meicanAccount = meicanAccountService.getOne(Wrappers.<MeicanAccount>lambdaQuery()
                .eq(MeicanAccount::getAccountName, account)
                .last("LIMIT 1"));
        if (meicanAccount == null) {
            return JsonResult.get(HttpReturnEnums.SystemError, false, "账号不存在");
        }

        Date now = new Date();
        MeicanAccountDishCheck dishCheck = meicanAccountDishCheckService.getOne(Wrappers.<MeicanAccountDishCheck>lambdaQuery()
                .eq(MeicanAccountDishCheck::getAccountName, account)
                .last("LIMIT 1"));
        if (dishCheck == null) {
            dishCheck = MeicanAccountDishCheck.builder()
                    .accountName(account)
                    .noOrderDishes("")
                    .likes("")
                    .restrictions("")
                    .createDate(now)
                    .build();
        }
        dishCheck.setExpireDate(request.getExpireDate());
        if (request.getNoOrderDishes() != null || request.getBlackList() != null) {
            dishCheck.setNoOrderDishes(firstText(request.getNoOrderDishes(), request.getBlackList()));
        }
        if (request.getLikes() != null) {
            dishCheck.setLikes(request.getLikes());
        }
        if (request.getRestrictions() != null) {
            dishCheck.setRestrictions(request.getRestrictions());
        }
        dishCheck.setUpdateDate(now);
        return JsonResult.get(meicanAccountDishCheckService.saveOrUpdate(dishCheck));
    }

    @Operation(summary = "根据偏好推荐一个菜品")
    @GetMapping("/recommendation")
    public JsonResult<AiDishResult> recommendDish(
            @RequestHeader(value = "X-Meican-Account", required = false) String accountHeader,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam(required = false) String date) {
        String account = resolveAccount(accountHeader, authorization);
        String orderDate = normalizeDate(date);
        MeicanAccountDishCheck dishCheck = meicanAccountDishCheckService.getOne(Wrappers.<MeicanAccountDishCheck>lambdaQuery()
                .eq(MeicanAccountDishCheck::getAccountName, account)
                .last("LIMIT 1"));
        List<String> recentDishes = meicanBookingService.recentSuccessBooking(account, 5);
        UserPreference preference = UserPreference.builder()
                .accountName(account)
                .orderDate(orderDate)
                .likes(activeDishCheck(dishCheck) ? convertSettings(dishCheck.getLikes()) : List.of("无"))
                .restrictions(activeDishCheck(dishCheck) ? convertSettings(dishCheck.getRestrictions()) : List.of("无"))
                .blacklist(activeDishCheck(dishCheck) ? convertSettings(dishCheck.getNoOrderDishes()) : List.of("无"))
                .recentDishes(recentDishes)
                .build();
        return JsonResult.get(dishRecommender.recommend(preference));
    }

    private String resolveAccount(String accountHeader, String authorization) {
        if (StringUtils.hasText(accountHeader)) {
            return accountHeader.trim();
        }
        if (StringUtils.hasText(authorization) && authorization.startsWith("Bearer ")) {
            return authorization.substring(7).trim();
        }
        throw new IllegalArgumentException("缺少 X-Meican-Account 请求头");
    }

    private String normalizeDate(String date) {
        if (StringUtils.hasText(date)) {
            return date.trim();
        }
        return LocalDate.now().toString();
    }

    private String firstText(String... values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return "";
    }

    private boolean activeDishCheck(MeicanAccountDishCheck dishCheck) {
        return dishCheck != null
                && StringUtils.hasText(dishCheck.getExpireDate())
                && dishCheck.getExpireDate().compareTo(LocalDate.now().toString()) >= 0;
    }

    private List<String> convertSettings(String settings) {
        return Optional.ofNullable(settings)
                .map(e -> e.replace("，", ","))
                .map(e -> e.replace("\n", ","))
                .map(e -> e.split(","))
                .map(Arrays::stream)
                .map(stream -> stream.map(String::trim).filter(StringUtils::hasText))
                .map(Stream::toList)
                .filter(list -> !list.isEmpty())
                .orElse(Collections.emptyList());
    }

    @Data
    public static class DifyOrderRequest {
        private String date;
        private String dishName;
        private String orderDish;
    }

    @Data
    public static class DifyDateRequest {
        private String date;
    }

    @Data
    public static class DifyPasswordRequest {
        private String password;
    }

    @Data
    public static class DifyAutoEatConfigRequest {
        private String expireDate;
        private String noOrderDishes;
        private String blackList;
        private String likes;
        private String restrictions;
    }

    @Data
    public static class DifyAccountInfo {
        private String accountName;
        private boolean hasPassword;
        private boolean hasCookie;
    }
}
