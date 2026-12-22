package com.materialstudio.template.model;

public class Template {
    private String id;
    private String title;
    private String category;
    private String coverUrl;
    private String description;
    private int requiredImageCount;
    private String acceptedMimeTypesRaw;   // 逗号分隔
    private long maxFileSizeBytes;
    private String resultRatio;
    private int estimatedSeconds;
    private int sortOrder;
    private boolean active;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getCoverUrl() { return coverUrl; }
    public void setCoverUrl(String coverUrl) { this.coverUrl = coverUrl; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public int getRequiredImageCount() { return requiredImageCount; }
    public void setRequiredImageCount(int requiredImageCount) { this.requiredImageCount = requiredImageCount; }
    public String getAcceptedMimeTypesRaw() { return acceptedMimeTypesRaw; }
    public void setAcceptedMimeTypesRaw(String acceptedMimeTypesRaw) { this.acceptedMimeTypesRaw = acceptedMimeTypesRaw; }
    public long getMaxFileSizeBytes() { return maxFileSizeBytes; }
    public void setMaxFileSizeBytes(long maxFileSizeBytes) { this.maxFileSizeBytes = maxFileSizeBytes; }
    public String getResultRatio() { return resultRatio; }
    public void setResultRatio(String resultRatio) { this.resultRatio = resultRatio; }
    public int getEstimatedSeconds() { return estimatedSeconds; }
    public void setEstimatedSeconds(int estimatedSeconds) { this.estimatedSeconds = estimatedSeconds; }
    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
