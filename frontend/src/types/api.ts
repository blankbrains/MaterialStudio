// ===== 与 Java 接口契约对应的类型 =====

export interface TemplateCard {
  id: string;
  title: string;
  category: string;
  coverUrl: string;
  description: string;
  requiredImageCount: number;
  acceptedMimeTypes: string[];
  maxFileSizeBytes: number;
  resultRatio: string;
  estimatedSeconds: number;
}

export interface TemplateSlot {
  slotIndex: number;
  label: string;
  hint?: string | null;
}

export interface TemplateDetail extends TemplateCard {
  sampleImageUrl: string;
  slots: TemplateSlot[];
}

export interface TemplateListResponse {
  categories: string[];
  activeCategory: string | null;
  items: TemplateCard[];
}

export type TaskStatus = "PENDING" | "PROCESSING" | "SUCCEEDED" | "FAILED" | "CANCELLED" | "EXPIRED";
export type TaskStage = "QUEUED" | "ASSET_CHECK" | "GENERATE" | "FINALIZE" | "DONE";

export interface TaskFailure {
  stage: TaskStage | string;
  code: string;
  message: string;
}

export interface TaskStageLogView {
  stage: string;
  event: string;
  message: string | null;
  durationMs: number;
  at: string | null;
}

export interface TaskView {
  id: number;
  templateId: string;
  templateTitle: string | null;
  templateCoverUrl: string | null;
  status: TaskStatus;
  currentStage: TaskStage;
  progress: number;
  promptText: string | null;
  resultUrl: string | null;
  failure: TaskFailure | null;
  stages?: TaskStageLogView[] | null;
  createdAt: string | null;
  startedAt?: string | null;
  finishedAt?: string | null;
}

export interface TaskSubmitResponse {
  taskId: number;
  status: TaskStatus;
  currentStage: TaskStage;
  createdAt: string | null;
  statusUrl: string;
}

export interface PageResult<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
  hasNext: boolean;
}

export interface UploadResponse {
  assetId: number;
  templateId: string;
  slotIndex: number;
  originalName: string;
  mimeType: string;
  sizeBytes: number;
  url: string;
  createdAt: string | null;
}
