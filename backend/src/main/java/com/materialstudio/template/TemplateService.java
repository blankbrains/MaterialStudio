package com.materialstudio.template;

import com.materialstudio.common.BizException;
import com.materialstudio.common.ErrorCode;
import com.materialstudio.template.dto.TemplateCardView;
import com.materialstudio.template.dto.TemplateDetailView;
import com.materialstudio.template.dto.TemplateListView;
import com.materialstudio.template.dto.TemplateSlotView;
import com.materialstudio.template.mapper.TemplateMapper;
import com.materialstudio.template.model.Template;
import com.materialstudio.template.model.TemplateSlot;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;

@Service
public class TemplateService {
    private final TemplateMapper mapper;

    public TemplateService(TemplateMapper mapper) {
        this.mapper = mapper;
    }

    public TemplateListView list(String category) {
        List<String> categories = mapper.findActiveCategories();
        String active = normalizeCategory(category);
        List<TemplateCardView> items = mapper.findActive(active).stream().map(TemplateService::toCard).toList();
        return new TemplateListView(categories, active, items);
    }

    public TemplateDetailView detail(String id) {
        Template t = mapper.findById(id);
        if (t == null || !t.isActive()) {
            throw new BizException(ErrorCode.TEMPLATE_NOT_FOUND);
        }
        List<TemplateSlotView> slots = mapper.findSlots(id).stream()
                .map(s -> new TemplateSlotView(s.getSlotIndex(), s.getLabel(), s.getHint()))
                .toList();
        String sample = "/demo/samples/" + t.getId() + ".jpg";
        return new TemplateDetailView(t.getId(), t.getTitle(), t.getCategory(), t.getCoverUrl(), t.getDescription(),
                t.getRequiredImageCount(), splitMimes(t), t.getMaxFileSizeBytes(), t.getResultRatio(),
                t.getEstimatedSeconds(), sample, slots);
    }

    private static String normalizeCategory(String category) {
        if (category == null) return null;
        String c = category.trim();
        if (c.isEmpty() || "全部".equals(c) || "all".equalsIgnoreCase(c)) return null;
        return c;
    }

    /** 读取启用中的模板；不存在或已下架抛 TEMPLATE_NOT_FOUND。 */
    public Template requireActive(String id) {
        if (id == null || id.isBlank()) {
            throw new BizException(ErrorCode.TEMPLATE_NOT_FOUND);
        }
        Template t = mapper.findById(id);
        if (t == null || !t.isActive()) {
            throw new BizException(ErrorCode.TEMPLATE_NOT_FOUND);
        }
        return t;
    }

    public static List<String> splitMimes(Template t) {
        if (t.getAcceptedMimeTypesRaw() == null || t.getAcceptedMimeTypesRaw().isBlank()) return List.of();
        return Arrays.stream(t.getAcceptedMimeTypesRaw().split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    static TemplateCardView toCard(Template t) {
        return new TemplateCardView(t.getId(), t.getTitle(), t.getCategory(), t.getCoverUrl(), t.getDescription(),
                t.getRequiredImageCount(), splitMimes(t), t.getMaxFileSizeBytes(), t.getResultRatio(), t.getEstimatedSeconds());
    }
}
