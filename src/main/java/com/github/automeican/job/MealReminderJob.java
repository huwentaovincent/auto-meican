package com.github.automeican.job;

import com.github.automeican.config.MeicanReminderProperties;
import com.github.automeican.dto.DishesResponse;
import com.github.automeican.remote.MeicanClient;
import com.github.automeican.service.DingTalkBotClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "meican.reminder", name = "enabled", havingValue = "true")
public class MealReminderJob {

    private static final List<String> DEFAULT_REMINDER_TEXTS = List.of(
            "今天是 {date}，午饭这件小事可以先安排一下。想看菜单的话，直接在群里问我：今天有什么吃的。",
            "{date} 的午餐提醒到了。先订上，下午少一件惦记的事。",
            "到点了，今天午餐别忘记看一眼。可以问我“今天有什么吃的”，也可以直接说“帮我订 XX”。",
            "今天是 {date}。如果还没订餐，现在处理一下刚刚好。",
            "午餐提醒：今天想吃什么可以开始选了。犹豫的话，先问我菜单。",
            "今天的订餐窗口别错过。发“今天有什么吃的”我帮你看。",
            "{date}，记得给中午的自己留一份饭。想订哪份，直接告诉我。",
            "饭点前的小提醒：今天的餐可以安排了。看菜单、订餐、取消预订都可以直接叫我。",
            "今天也要好好吃饭。还没订的话，现在可以看一下菜单。",
            "午餐计划时间到。可以问我菜品，也可以直接让我帮你订。",
            "{date} 的订餐提醒：别等忙起来才想起午饭。",
            "轻轻提醒一下：今天的午餐可以下单了。"
    );

    private final MeicanReminderProperties reminderProperties;
    private final DingTalkBotClient dingTalkBotClient;
    private final MeicanClient meicanClient;
    private final DeepSeekChatModel chatModel;

    @Scheduled(cron = "${meican.reminder.cron:0 30 10 * * *}", zone = "${meican.reminder.zone:Asia/Shanghai}")
    public void remind() {
        LocalDate today = LocalDate.now(ZoneId.of(reminderProperties.getZone()));
        String text = buildReminderText(today.toString(), loadDishes(today.toString()));
        dingTalkBotClient.sendMarkdown(reminderProperties.getTitle(), text);
    }

    private String buildReminderText(String date, List<DishesResponse> dishes) {
        String text = generateReminderText(date, dishes)
                .replace("{date}", date)
                .replace("{account}", StringUtils.hasText(reminderProperties.getAccount()) ? reminderProperties.getAccount() : "");

        if (!reminderProperties.isIncludeDishes()) {
            return text;
        }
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
                    .append(" 个菜品，可在钉钉机器人中继续查看\n");
        }
        return builder.toString();
    }

    private List<DishesResponse> loadDishes(String date) {
        if (!StringUtils.hasText(reminderProperties.getAccount())) {
            log.warn("未配置 meican.reminder.account，跳过菜品列表");
            return List.of();
        }
        try {
            return meicanClient.currentDishList(reminderProperties.getAccount(), date);
        } catch (Exception exc) {
            log.warn("查询今日菜品失败，提醒将不包含菜单", exc);
            return List.of();
        }
    }

    private String generateReminderText(String date, List<DishesResponse> dishes) {
        if (!reminderProperties.isAiEnabled()) {
            return selectReminderTemplate(date);
        }
        try {
            var options = DeepSeekChatOptions.builder()
                    .model(reminderProperties.getAiModel())
                    .temperature(1.25)
                    .maxTokens(120)
                    .build();
            Prompt prompt = new Prompt(
                    List.of(
                            new SystemMessage("""
                                    你是公司钉钉群里的午餐提醒机器人。
                                    写一条中文午餐订餐提醒，并自然带上今天菜单里的几个菜名，要求：
                                    - 语气自然、轻松、像同事顺手提醒，不要像公告
                                    - 不要使用 emoji
                                    - 不要使用 Markdown 标题
                                    - 1 到 3 句话，总长度不超过 140 个中文字符
                                    - 必须提醒大家可以在群里问“今天有什么吃的”或直接说“帮我订 XX”
                                    - 只能使用用户提供的菜名，不要编造菜名、餐厅或截止时间
                                    - 如果没有提供菜名，就说明菜单暂时没拿到
                                    - 每天表达要有一点变化
                                    只输出提醒正文。
                                    """),
                            new UserMessage("今天日期：" + date + "\n今日菜单：" + dishNamesForPrompt(dishes))
                    ),
                    options
            );
            String text = chatModel.call(prompt).getResults().get(0).getOutput().getText();
            if (StringUtils.hasText(text)) {
                return text.trim();
            }
        } catch (Exception exc) {
            log.warn("生成 AI 订餐提醒失败，使用本地模板兜底", exc);
        }
        return selectReminderTemplate(date);
    }

    private String dishNamesForPrompt(List<DishesResponse> dishes) {
        if (CollectionUtils.isEmpty(dishes)) {
            return "未获取到";
        }
        int maxDishes = Math.max(1, reminderProperties.getMaxDishes());
        return dishes.stream()
                .limit(maxDishes)
                .map(DishesResponse::getName)
                .filter(StringUtils::hasText)
                .toList()
                .toString();
    }

    private String selectReminderTemplate(String date) {
        List<String> templates = configuredReminderTexts();
        int index = Math.floorMod(LocalDate.parse(date).toEpochDay(), templates.size());
        return templates.get(index);
    }

    private List<String> configuredReminderTexts() {
        List<String> templates = new ArrayList<>();
        if (reminderProperties.getTexts() != null) {
            reminderProperties.getTexts().stream()
                    .filter(StringUtils::hasText)
                    .map(String::trim)
                    .forEach(templates::add);
        }
        if (templates.isEmpty() && StringUtils.hasText(reminderProperties.getText())) {
            templates.add(reminderProperties.getText());
        }
        return templates.isEmpty() ? DEFAULT_REMINDER_TEXTS : templates;
    }
}
