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
        Set<String> existingCommonAreaCodes=new HashSet<>();
        for(var location:all){
            if(location.getLocationType()==LocationType.COMMON_AREA){
                existingCommonAreaCodes.add(location.getCode());
                continue;
            }
            if(location.getLocationType()!=LocationType.UNIT||location.getParentId()==null)continue;
            var building=byId.get(location.getParentId());
            if(building==null||building.getLocationType()!=LocationType.BUILDING)continue;
            existingUnitKeys.add(unitKey(building.getCode(),location.getCode()));
        }
        var newUnits=official.units().stream()
            .filter(unit->!existingUnitKeys.contains(unitKey(unit.buildingNo(),unit.unitNo())))
            .toList();
        // 이미 반영한 공용 위치는 사람이 확인하는 이름 코드로 대조해 검토 목록에서 숨긴다.
        var newReviewItems=official.excludedUnits().stream()
            .filter(item->!existingCommonAreaCodes.contains(commonAreaCode(item)))
            .toList();
        int nonResidentialCount=(int)newReviewItems.stream()
            .filter(item->item.classification()==BuildingRegisterClient.UnitClassification.NON_RESIDENTIAL_CANDIDATE)
            .count();
        int reviewCount=newReviewItems.size()-nonResidentialCount;
        // 이미 같은 단지에 등록된 세대와 공용 위치는 다시 선택하거나 생성할 수 없도록 미리보기에서 제외한다.
        return new Preview(newUnits,newReviewItems.size(),official.sourceCount(),nonResidentialCount,
            reviewCount,newReviewItems,official.units().size()-newUnits.size());
    }
    private static String commonAreaCode(BuildingRegisterClient.ExcludedUnit row){
        String name=String.join(" ",row.buildingName(),row.unitName()).trim();
        if(name.isBlank())name=row.buildingLabel();
        return name;
    }
    private static String unitKey(String buildingCode,String unitCode){
        return normalizeCode(buildingCode,"동")+"\u0000"+normalizeCode(unitCode,"호");
    }
    private static String normalizeCode(String value,String suffix){
        String code=value==null?"":value.trim();
        return code.endsWith(suffix)?code.substring(0,code.length()-suffix.length()).trim():code;
    }
    public enum ReviewAction { UNIT, COMMON_AREA, EXCLUDE }
    public record ReviewDecision(String recordId, ReviewAction action){}
    public record Result(int createdBuildings,int createdVirtualBuildings,int createdUnits,int existingUnits,int createdCommonAreas,int existingCommonAreas,int excludedReviews){
        public Result(int buildings,int virtualBuildings,int units,int existing){this(buildings,virtualBuildings,units,existing,0,0,0);}
    }
    public Result commit(long org,long complex,long rootId,BuildingRegisterClient.Parcel parcel,List<String> selectedIds){
        return commit(org,complex,rootId,parcel,selectedIds,List.of());
    }
    public Result commit(long org,long complex,long rootId,BuildingRegisterClient.Parcel parcel,List<String> selectedIds,List<ReviewDecision> reviews){
        if(selectedIds==null||reviews==null||selectedIds.size()+reviews.size()>10000
            ||new HashSet<>(selectedIds).size()!=selectedIds.size()||(selectedIds.isEmpty()&&reviews.isEmpty()))throw bad();
        var selected=new HashSet<>(selectedIds);
        var official=client.preview(parcel);
        var units=new ArrayList<>(official.units().stream().filter(u->selected.contains(u.recordId())).toList());
        if(units.size()!=selected.size())throw conflict();
        var excludedById=new HashMap<String,BuildingRegisterClient.ExcludedUnit>();
        official.excludedUnits().forEach(u->excludedById.put(u.recordId(),u));
        var common=new ArrayList<BuildingRegisterClient.ExcludedUnit>();
        var seen=new HashSet<String>();
        int excluded=0;
        for(var decision:reviews){
            if(decision==null||decision.recordId()==null||decision.action()==null||!seen.add(decision.recordId())||selected.contains(decision.recordId()))throw bad();
            var row=excludedById.get(decision.recordId());
            if(row==null)throw conflict();
            switch(decision.action()){
                case EXCLUDE -> excluded++;
                case COMMON_AREA -> {
                    if(row.unitName().isBlank()&&row.buildingLabel().isBlank())throw bad();
                    if(commonAreaCode(row).length()>100)throw bad();
                    common.add(row);
                }
                case UNIT -> {
                    // Explicit review permits ambiguous use/format, not missing or reserved identifiers.
                    if(row.classification()==BuildingRegisterClient.UnitClassification.NON_RESIDENTIAL_CANDIDATE
                        ||!BuildingRegisterClient.validUnit(row.unitName())
                        ||(!row.buildingName().isBlank()&&!BuildingRegisterClient.validBuilding(row.buildingName())))throw bad();
                    boolean virtual=row.buildingName().isBlank();
                    String bc=virtual?BuildingRegisterClient.NO_DONG_CODE:BuildingRegisterClient.code(row.buildingName(),"동");
                    String uc=BuildingRegisterClient.code(row.unitName(),"호");
                    String name=BuildingRegisterClient.displayUnitName(row.unitName());
                    units.add(new BuildingRegisterClient.Unit(row.recordId(),bc,uc,virtual?BuildingRegisterClient.NO_DONG_NAME:row.buildingName(),name,"","",row.buildingLabel(),"",virtual));
                }
            }
        }
        var unitKeys=new HashSet<String>();
        for(var unit:units)if(!unitKeys.add(unitKey(unit.buildingNo(),unit.unitNo())))throw conflict();
        final int excludedReviews=excluded;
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
            int createdCommon=0,existingCommon=0;
            var rootChildren=children.computeIfAbsent(rootId,k->new HashMap<>());
            for(var row:common){
                // 위치 코드도 화면에서 바로 알아볼 수 있도록 공용 위치 이름을 사용한다.
                String code=commonAreaCode(row);
                var old=rootChildren.get(code);
                if(old!=null){
                    if(old.getLocationType()!=LocationType.COMMON_AREA||old.getStatus()!=LocationStatus.ACTIVE)throw conflict();
                    existingCommon++;continue;
                }
                String name=commonAreaCode(row);
                if(name.length()>200)throw bad();
                var added=locations.save(new Location(org,complex,root,LocationType.COMMON_AREA,code,name));
                rootChildren.put(code,added);createdCommon++;
            }
            locations.flush();
            return new Result(buildings,virtualBuildings,created,existing,createdCommon,existingCommon,excludedReviews);
        });
    }
    private static ResponseStatusException bad(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");}
}
