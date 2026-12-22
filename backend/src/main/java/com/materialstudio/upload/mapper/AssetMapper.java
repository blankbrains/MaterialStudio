package com.materialstudio.upload.mapper;

import com.materialstudio.upload.model.Asset;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AssetMapper {
    int insert(Asset asset);

    Asset findByIdAndUser(@Param("id") long id, @Param("userId") long userId);

    Asset findById(@Param("id") long id);

    int markRemoved(@Param("id") long id, @Param("userId") long userId);

    int countInUse(@Param("assetId") long assetId);
}
