import { NavLink } from "react-router-dom";
import {
  LayoutDashboard,
  Package,
  QrCode,
  Repeat,
  User,
  ShieldCheck,
  LogOut,
  Thermometer,
  ShieldAlert,
  TrendingUp,
  Award,
  Blocks,
  Bell,
  AlertOctagon,
} from "lucide-react";
import { useAuth, ROLES } from "../../context/AuthContext";

const items = [
  { to: "/app/dashboard", label: "Dashboard", icon: LayoutDashboard },
  { to: "/app/batches", label: "Batches", icon: Package },
  { to: "/app/cold-chain", label: "Cold chain", icon: Thermometer },
  { to: "/app/notifications", label: "Alert center", icon: Bell },
  { to: "/app/recalls", label: "Recalls", icon: AlertOctagon },
  { to: "/app/anomalies", label: "Anomaly center", icon: ShieldAlert },
  { to: "/app/forecasts", label: "AI forecasts", icon: TrendingUp },
  { to: "/app/trust-scores", label: "Trust scores", icon: Award },
  { to: "/app/blockchain", label: "Blockchain", icon: Blocks },
  { to: "/app/transfers", label: "Supply chain", icon: Repeat },
  { to: "/app/verify", label: "Verify", icon: QrCode },
  { to: "/app/profile", label: "Profile", icon: User },
  { to: "/app/admin", label: "Admin", icon: ShieldCheck, roles: [ROLES.ADMIN] },
];

export default function Sidebar({ onNavigate }) {
  const { user, logout } = useAuth();

  const visible = items.filter((item) => !item.roles || item.roles.includes(user?.role));

  return (
    <aside className="w-60 shrink-0 bg-[#071A3D] border-r border-[#73D9C2]/20 flex flex-col h-full text-[#E5FFF5]">
      <div className="h-16 flex items-center px-6 border-b border-[#73D9C2]/20">
        <span className="text-h3 text-[#E5FFF5] font-bold">MedChain</span>
      </div>

      <nav className="flex-1 py-4">
        {visible.map(({ to, label, icon: Icon }) => (
          <NavLink
            key={to}
            to={to}
            onClick={onNavigate}
            className={({ isActive }) =>
              `flex items-center gap-3 px-6 py-2.5 text-body border-l-2 transition-colors ${
                isActive
                  ? "border-[#73D9C2] text-[#E5FFF5] bg-[#174EA6]/45 font-medium"
                  : "border-transparent text-[#9CC2D9] hover:text-[#E5FFF5] hover:bg-[#73D9C2]/10"
              }`
            }
          >
            {({ isActive }) => (
              <>
                <Icon size={18} className={isActive ? "text-[#73D9C2]" : ""} />
                {label}
              </>
            )}
          </NavLink>
        ))}
      </nav>

      <div className="border-t border-[#73D9C2]/20 p-4">
        <div className="px-2 mb-3">
          <p className="text-body text-[#E5FFF5] font-medium truncate">{user?.name}</p>
          <p className="text-small text-[#9CC2D9] truncate">{user?.organization}</p>
        </div>
        <button
          onClick={logout}
          className="flex items-center gap-2 px-2 py-1.5 text-small text-[#9CC2D9] hover:text-red-400 w-full rounded-xs"
        >
          <LogOut size={16} /> Log out
        </button>
      </div>
    </aside>
  );
}
