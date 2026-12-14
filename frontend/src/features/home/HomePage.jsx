import { useAuth } from '../member/AuthProvider';
import HomeHeader from "./HomeHeader";
import HeroSection from "./HeroSection";
import ServiceEntrySection from "./ServiceEntrySection";
import FeatureSection from "./FeatureSection";
import AISection from "./AISection";
import HomeFooter from "./HomeFooter";
export default function HomePage(){
 const {loggedIn,user}=useAuth();
 const signed=Boolean(loggedIn&&user);
 return <div className="min-h-screen bg-fixops-background text-fixops-text">
  <a href="#home-main" className="sr-only focus:not-sr-only">본문으로 이동</a>
  <HomeHeader signed={signed}/>
  <main id="home-main"><HeroSection signed={signed}/><ServiceEntrySection signed={signed}/><FeatureSection/><AISection/></main>
  <HomeFooter/>
 </div>;
}
