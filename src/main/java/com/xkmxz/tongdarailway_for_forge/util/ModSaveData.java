package com.xkmxz.tongdarailway_for_forge.util;

import com.xkmxz.tongdarailway_for_forge.railway.RailwayMap;
import com.xkmxz.tongdarailway_for_forge.railway.RegionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ModSaveData extends SavedData {
    public static final String NAME = "tongdarailway_mod_railway_data";
    private final Map<RegionPos, RailwayMap> regionRailways = new ConcurrentHashMap<>();

    public synchronized void putRailwayMap(RegionPos regionPos, RailwayMap railwayMap) {
        regionRailways.put(regionPos, railwayMap);
        setDirty();
    }

    public RailwayMap getRailwayMap(RegionPos regionPos) {
        return regionRailways.get(regionPos);
    }

    @Override
    public synchronized void save(File file) {
        super.save(file);
    }

    public static ModSaveData create() {
        return new ModSaveData();
    }

    @Override
    public @NotNull CompoundTag save(CompoundTag pCompoundTag) {
        ListTag listTag = new ListTag();
        regionRailways.forEach((pos, railwayMap) -> {
            CompoundTag compoundTag = new CompoundTag();
            compoundTag.put("RegionPos", pos.toNBT());
            compoundTag.put("RailwayMap", railwayMap.toNBT());
            listTag.add(compoundTag);
        });
        pCompoundTag.put("RailwayData", listTag);
        return pCompoundTag;
    }

    public static ModSaveData load(CompoundTag nbt) {
        ModSaveData data = ModSaveData.create();
        ListTag listNBT = (ListTag) nbt.get("RailwayData");
        if (listNBT != null) {
            for (Tag value : listNBT) {
                CompoundTag tag = (CompoundTag) value;
                RegionPos regionPos = RegionPos.fromNBT((ListTag) tag.get("RegionPos"));
                CompoundTag dataTag = (CompoundTag) tag.get("RailwayMap");
                RailwayMap railwayMap;
                if (dataTag != null) {
                    railwayMap = RailwayMap.fromNBT(dataTag);
                    data.regionRailways.put(regionPos, railwayMap);
                }
            }
        }

        return data;
    }

    public static ModSaveData get(ServerLevel level) {
        DimensionDataStorage dataStorage = level.getDataStorage();
        return dataStorage.computeIfAbsent(ModSaveData::load, ModSaveData::create, ModSaveData.NAME);
    }
}
