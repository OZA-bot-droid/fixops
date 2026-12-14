import OperationalDashboard from './OperationalDashboard';
export default function TechnicianDashboard(props){
 return <OperationalDashboard {...props} title="나의 업무 현황" description="담당 작업, 접수 가능한 신고 및 방문 일정을 확인하세요." roleLabel="현장 기술자" order={["/workorder", "/booking", "/inventory", "/asset", "/ai"]} metricOrder={["orders", "reports", "bookings", "requests"]} reportCta={false}/>;
}
