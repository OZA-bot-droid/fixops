import OperationalDashboard from './OperationalDashboard';
export default function HouseholdDashboard(props){
 return <OperationalDashboard {...props} title="우리 집 시설관리" description="우리 세대의 고장 신고 및 예약 현황을 확인하세요." roleLabel="세대 사용자" order={["/workorder", "/booking"]} metricOrder={["reports", "bookings"]} reportCta={true}/>;
}
