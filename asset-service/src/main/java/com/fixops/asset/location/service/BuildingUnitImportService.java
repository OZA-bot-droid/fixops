package com.fixops.asset.location.service;

import com.fixops.asset.location.entity.*;
import com.fixops.asset.location.repository.LocationRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.*;

@Service
public class BuildingUnitImportService {
    private final BuildingRegisterClient client;
    private final LocationRepository locations;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    public BuildingUnitImportService(BuildingRegisterClient client,LocationRepository locations,JdbcTemplate db,TransactionTemplate tx){
        this.client=client;this.locations=locations;this.db=db;this.tx=tx;
    }
    public record Preview(List<BuildingRegisterClient.Unit> units,int excludedCount,int sourceCount,
                          int nonResidentialCount,int reviewCount,List<BuildingRegisterClient.ExcludedUnit> excludedUnits,
                          int existingUnitCount){}
    public Preview preview(long org,long complex,BuildingRegisterClient.Parcel parcel){
        var official=client.preview(parcel);
        var all=locations.findAllByOrganizationIdAndComplexIdOrderById(org,complex);
        Map<Long,Location> byId=new HashMap<>();
        all.forEach(location->byId.put(location.getId(),location));
        Set<String> existingUnitKeys=new HashSet<>();
        for(var location:all){
            if(location.getLocationType()!=LocationType.UNIT||location.getParentId()==null)continue;
            var building=byId.get(location.getParentId());
            if(building==null||building.getLocationType()!=LocationType.BUILDING)continue;
            existingUnitKeys.add(unitKey(building.getCode(),location.getCode()));
        }
        var newUnits=official.units().stream()
            .filter(unit->!existingUnitKeys.contains(unitKey(unit.buildingNo(),unit.unitNo())))
            .toList();
        // 이미 같은 단지에 등록된 세대는 다시 선택하거나 생성할 수 없도록 미리보기에서 제외한다.
        return new Preview(newUnits,official.excludedCount(),official.sourceCount(),official.nonResidentialCount(),
            official.reviewCount(),official.excludedUnits(),official.units().size()-newUnits.size());
    }
    private static String unitKey(String buildingCode,String unitCode){
        return normalizeCode(buildingCode,"동")+"\u0000"+normalizeCode(unitCode,"호");
    }
    private static String normalizeCode(String value,String suffix){
        String code=value==null?"":value.trim();
        return code.endsWith(suffix)?code.substring(0,code.length()-suffix.length()).trim():code;
    }
    public record Result(int createdBuildings,int createdVirtualBuildings,int createdUnits,int existingUnits){}
    public Result commit(long org,long complex,long rootId,BuildingRegisterClient.Parcel parcel,List<String> selectedIds){
        if(selectedIds==null||selectedIds.isEmpty()||selectedIds.size()>10000||new HashSet<>(selectedIds).size()!=selectedIds.size())
            throw bad();
        var selected=new HashSet<>(selectedIds);
        var units=client.preview(parcel).units().stream().filter(u->selected.contains(u.recordId())).toList();
        if(units.size()!=selected.size())throw conflict();
        // Re-read official records rather than trusting browser-supplied location codes.
        return tx.execute(status->{
            db.queryForList("select pg_advisory_xact_lock(hashtextextended(?, 67182))","building-import:"+org+":"+complex);
            var all=locations.findAllByOrganizationIdAndComplexIdOrderById(org,complex);
            var root=all.stream().filter(l->l.getId().equals(rootId)&&l.getParentId()==null&&l.getLocationType()==LocationType.COMPLEX&&l.getStatus()==LocationStatus.ACTIVE)
                .findFirst().orElseThrow(BuildingUnitImportService::conflict);
            Map<Long,Map<String,Location>> children=new HashMap<>();
            for(var l:all)if(l.getParentId()!=null)children.computeIfAbsent(l.getParentId(),k->new HashMap<>()).put(l.getCode(),l);
            int buildings=0,virtualBuildings=0,created=0,existing=0;
            for(var u:units){
                var byCode=children.computeIfAbsent(rootId,k->new HashMap<>());
                var building=byCode.get(u.buildingNo());
                if(building==null){
                    building=locations.saveAndFlush(new Location(org,complex,root,LocationType.BUILDING,u.buildingNo(),u.buildingName()));
                    byCode.put(u.buildingNo(),building);
                    if(u.virtualBuilding())virtualBuildings++;
                    else buildings++;
                }
                if(building.getLocationType()!=LocationType.BUILDING||building.getStatus()!=LocationStatus.ACTIVE)throw conflict();
                var byUnit=children.computeIfAbsent(building.getId(),k->new HashMap<>());
                var old=byUnit.get(u.unitNo());
                if(old!=null){
                    if(old.getLocationType()!=LocationType.UNIT||old.getStatus()!=LocationStatus.ACTIVE)throw conflict();
                    existing++;continue;
                }
                var added=locations.save(new Location(org,complex,building,LocationType.UNIT,u.unitNo(),u.unitName()));
                byUnit.put(u.unitNo(),added);created++;
            }
            locations.flush();
            return new Result(buildings,virtualBuildings,created,existing);
        });
    }
    private static ResponseStatusException bad(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");}
}
