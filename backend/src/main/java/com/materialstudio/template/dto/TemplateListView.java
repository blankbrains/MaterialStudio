package com.materialstudio.template.dto;

import java.util.List;

public record TemplateListView(List<String> categories, String activeCategory, List<TemplateCardView> items) {}
