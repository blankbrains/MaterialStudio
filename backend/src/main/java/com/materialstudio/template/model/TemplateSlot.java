package com.materialstudio.template.model;

public class TemplateSlot {
    private Long id;
    private String templateId;
    private int slotIndex;
    private String label;
    private String hint;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTemplateId() { return templateId; }
    public void setTemplateId(String templateId) { this.templateId = templateId; }
    public int getSlotIndex() { return slotIndex; }
    public void setSlotIndex(int slotIndex) { this.slotIndex = slotIndex; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getHint() { return hint; }
    public void setHint(String hint) { this.hint = hint; }
}
