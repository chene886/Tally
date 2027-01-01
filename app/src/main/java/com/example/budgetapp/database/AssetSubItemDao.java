package com.example.budgetapp.database;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface AssetSubItemDao {
    @Insert
    long insert(AssetSubItem item);

    @Update
    void update(AssetSubItem item);

    @Delete
    void delete(AssetSubItem item);

    @Query("SELECT * FROM asset_sub_items ORDER BY assetId ASC, sortOrder ASC, id ASC")
    LiveData<List<AssetSubItem>> getAllLive();

    @Query("SELECT * FROM asset_sub_items ORDER BY assetId ASC, sortOrder ASC, id ASC")
    List<AssetSubItem> getAllSync();

    @Query("SELECT * FROM asset_sub_items WHERE assetId = :assetId ORDER BY sortOrder ASC, id ASC")
    List<AssetSubItem> getByAssetSync(int assetId);

    @Query("SELECT COUNT(*) FROM asset_sub_items WHERE assetId = :assetId")
    int countByAsset(int assetId);

    @Query("SELECT COALESCE(SUM(amount), 0) FROM asset_sub_items WHERE assetId = :assetId")
    double sumByAsset(int assetId);

    @Query("DELETE FROM asset_sub_items WHERE assetId = :assetId AND source = :source")
    void deleteByAssetAndSource(int assetId, int source);

    @Query("DELETE FROM asset_sub_items WHERE assetId = :assetId")
    void deleteByAsset(int assetId);

    @Query("DELETE FROM asset_sub_items")
    void deleteAll();
}
