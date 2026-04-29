package com.github.automeican.job;

import com.github.automeican.config.MeicanReminderProperties;
import com.github.automeican.dto.DishesResponse;
import com.github.automeican.remote.MeicanClient;
import com.github.automeican.service.DingTalkBotClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "meican.reminder", name = "enabled", havingValue = "true")
public class MealReminderJob {

    private final MeicanReminderProperties reminderProperties;
    private final DingTalkBotClient dingTalkBotClient;
    private final MeicanClient meicanClient;

    @Scheduled(cron = "${meican.reminder.cron:0 30 10 * * *}", zone = "${meican.reminder.zone:Asia/Shanghai}")
    public void remind() {
        LocalDate today = LocalDate.now(ZoneId.of(reminderProperties.getZone()));
        String text = buildReminderText(today.toString());
        dingTalkBotClient.sendMarkdown(reminderProperties.getTitle(), text);
    }

    private String buildReminderText(String date) {
        String text = reminderProperties.getText()
                .replace("{date}", date)
                .replace("{account}", StringUtils.hasText(reminderProperties.getAccount()) ? reminderProperties.getAccount() : "");

        if (!reminderProperties.isIncludeDishes()) {
            return text;
        }
        if (!StringUtils.hasText(reminderProperties.getAccount())) {
            log.warn("已开启 include-dishes，但未配置 meican.reminder.account，跳过菜品列表");
            return text;
        }

        List<DishesResponse> dishes = meicanClient.currentDishList(reminderProperties.getAccount(), date);
        if (CollectionUtils.isEmpty(dishes)) {
            return text + "\n\n> 今日暂未查到可用菜品。";
        }
        StringBuilder builder = new StringBuilder(text)
                .append("\n\n### 今日可选菜品\n");
        int maxDishes = Math.max(1, reminderProperties.getMaxDishes());
        dishes.stream()
                .limit(maxDishes)
                .forEach(dish -> builder.append("- ")
                        .append(dish.getName())
                        .append(dish.getRestaurant() == null ? "" : "（" + dish.getRestaurant().getName() + "）")
                        .append("\n"));
        if (dishes.size() > maxDishes) {
            builder.append("- 还有 ")
                    .append(dishes.size() - maxDishes)
                    .append(" 个菜品，可在 Dify 中继续查看\n");
        }
        return builder.toString();
    }
}
