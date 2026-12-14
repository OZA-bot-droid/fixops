import OperationalDashboard from './OperationalDashboard';
export default function UserDashboard(props){
 return <OperationalDashboard {...props} title="나의 시설 요청" description="시설 고장 신고 및 방문 예약을 확인하세요." roleLabel="일반 사용자" order={["/workorder", "/booking"]} metricOrder={["reports", "bookings"]} reportCta={true}/>;
}
