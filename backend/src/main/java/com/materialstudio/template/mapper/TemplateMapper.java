package com.materialstudio.template.mapper;

import com.materialstudio.template.model.Template;
import com.materialstudio.template.model.TemplateSlot;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface TemplateMapper {
    List<String> findActiveCategories();

    List<Template> findActive(@Param("category") String category);

    Template findById(@Param("id") String id);

    List<TemplateSlot> findSlots(@Param("templateId") String templateId);
}
