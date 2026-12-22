package com.materialstudio.upload;

import java.nio.file.Path;

public interface StoragePort {
    /** 保存上传文件，返回相对存储根的路径 */
    String storeUpload(long userId, String ext, byte[] bytes);

    /** 读取存储根下的相对路径 */
    Path resolve(String relativePath);

    /** 删除相对路径文件（不存在不报错） */
    void delete(String relativePath);

    /** 存储根 */
    Path root();
}
