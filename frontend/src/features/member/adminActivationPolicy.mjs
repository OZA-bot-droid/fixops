export function activationAvailability(row,lifecycle,failed=false){
 if(row?.status!=="PENDING_ACTIVATION")return {visible:false,allowed:false,reason:"초대 수락 후 활성화할 수 있습니다."};
 if(failed)return {visible:true,allowed:false,reason:"서버 활성화 상태 조회 실패"};
 if(lifecycle?.enabled===true)return {visible:true,allowed:true,reason:""};
 if(lifecycle?.enabled===false)return {visible:true,allowed:false,reason:"서버 활성화 기능이 비활성화되어 있습니다."};
 return {visible:true,allowed:false,reason:"서버 활성화 상태 확인 중"};
}
