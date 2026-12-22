package com.materialstudio.task.stage;

import com.materialstudio.common.BizException;
import com.materialstudio.config.AppProperties;
import com.materialstudio.task.StageFailedException;
import com.materialstudio.task.TaskContext;
import com.materialstudio.task.model.TaskAsset;
import com.materialstudio.task.model.TaskStage;
import com.materialstudio.upload.StoragePort;
import com.materialstudio.upload.model.Asset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 阶段二：模拟生成。用首张素材通过 ImageIO 合成结果图（缩放裁剪 + 底部文字条），不调用任何 AI 服务。
 * 输入不可解码时降级为占位图仍视为成功；只有写文件失败才判定该阶段失败。
 */
@Component
public class GenerateStage implements StageHandler {
    private static final Logger log = LoggerFactory.getLogger(GenerateStage.class);

    private final TaskContextSupport support;

    public GenerateStage(TaskContextSupport support) {
        this.support = support;
    }

    @Override
    public TaskStage stage() {
        return TaskStage.GENERATE;
    }

    @Override
    public String label() {
        return "模拟生成";
    }

    @Override
    public void execute(TaskContext ctx) {
        AppProperties.Simulation sim = support.props.simulation();
        int width = sim.resultWidth();
        int height = sim.resultHeight();
        String title = ctx.task().getTemplateTitle() != null ? ctx.task().getTemplateTitle() : "素材工坊";
        String subtitle = ctx.task().getPromptText() != null && !ctx.task().getPromptText().isBlank()
                ? ctx.task().getPromptText() : "素材工坊 · 模拟生成";

        BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            BufferedImage src = readFirstAsset(ctx);
            if (src != null) {
                drawCover(g, src, width, height);
            } else {
                drawPlaceholderBackground(g, width, height);
            }
            // 底部半透明条 + 文字
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.55f));
            g.setColor(Color.BLACK);
            g.fillRect(0, (int) (height * 0.72), width, (int) (height * 0.28));
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 1f));
            g.setColor(Color.WHITE);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 44));
            g.drawString(ellipsis(title, 18), 48, (int) (height * 0.83));
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 30));
            g.drawString(ellipsis(subtitle, 26), 48, (int) (height * 0.92));
        } finally {
            g.dispose();
        }

        Path target = support.storage.resolve("results/" + ctx.task().getId() + ".png");
        Path tmp = target.resolveSibling(".tmp-" + ctx.task().getId() + ".png");
        try {
            Files.createDirectories(target.getParent());
            if (!ImageIO.write(canvas, "png", tmp.toFile())) {
                throw new StageFailedException("RESULT_WRITE_FAILED", "结果图片写入失败");
            }
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("任务 {} 写入结果图失败", ctx.task().getId(), e);
            try { Files.deleteIfExists(tmp); } catch (IOException ignored) { }
            throw new StageFailedException("RESULT_WRITE_FAILED", "结果图片写入失败");
        }
    }

    private BufferedImage readFirstAsset(TaskContext ctx) {
        for (TaskAsset ta : ctx.taskAssets()) {
            Asset asset = support.assetMapper.findById(ta.getAssetId());
            if (asset == null) continue;
            try {
                byte[] bytes = Files.readAllBytes(support.storage.resolve(asset.getStoredPath()));
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
                if (img != null) return img;
            } catch (IOException | BizException e) {
                log.warn("任务 {} 读取首个素材失败，尝试下一张: {}", ctx.task().getId(), e.getMessage());
            }
        }
        return null;
    }

    private static void drawCover(Graphics2D g, BufferedImage src, int width, int height) {
        double srcRatio = (double) src.getWidth() / src.getHeight();
        double dstRatio = (double) width / height;
        int sx, sy, sw, sh;
        if (srcRatio > dstRatio) {
            sh = src.getHeight();
            sw = (int) Math.round(sh * dstRatio);
            sx = (src.getWidth() - sw) / 2;
            sy = 0;
        } else {
            sw = src.getWidth();
            sh = (int) Math.round(sw / dstRatio);
            sx = 0;
            sy = (src.getHeight() - sh) / 2;
        }
        g.drawImage(src, 0, 0, width, height, sx, sy, sx + sw, sy + sh, null);
    }

    private static void drawPlaceholderBackground(Graphics2D g, int width, int height) {
        g.setColor(new Color(26, 29, 36));
        g.fillRect(0, 0, width, height);
        g.setColor(new Color(163, 196, 55));
        g.fillRect(0, 0, width, 12);
    }

    static String ellipsis(String s, int maxChars) {
        if (s == null) return "";
        return s.length() <= maxChars ? s : s.substring(0, maxChars - 1) + "…";
    }

    @Override
    public String successMessage(TaskContext ctx) {
        return "已生成 " + support.props.simulation().resultWidth() + "x" + support.props.simulation().resultHeight() + " 结果图";
    }
}
