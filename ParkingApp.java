package vn.edu.parking;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.sql.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Giao diện Swing và các thao tác nghiệp vụ cho đồ án Smart Parking. */
public class ParkingApp extends JFrame {
    private static final String DEFAULT_URL = "jdbc:sqlserver://localhost:1433;databaseName=smart_parking;encrypt=true;trustServerCertificate=true;";
    private static final String DB_URL = env("PARKING_DB_URL", DEFAULT_URL);
    private static final String DB_USER = env("PARKING_DB_USER", "parking_app");
    private static final String DB_PASSWORD = env("PARKING_DB_PASSWORD", "");
    private static final Color NAVY = new Color(23, 37, 84), BLUE = new Color(37, 99, 235);
    private final JLabel total = new JLabel("—"), occupied = new JLabel("—"), parkedCount = new JLabel("—"), revenue = new JLabel("—");
    private final DefaultTableModel parked = tableModel("ID", "Biển số", "Loại xe", "Vị trí", "Giờ vào");
    private final DefaultTableModel history = tableModel("ID", "Biển số", "Loại xe", "Vị trí", "Giờ vào", "Giờ ra", "Phí", "Trạng thái");
    private final DefaultTableModel spots = tableModel("Vị trí", "Loại xe", "Trạng thái", "Biển số");
    private final JTable parkedTable = new JTable(parked);
    private final JTextField plate = new JTextField(18);
    private final JComboBox<String> vehicleType = new JComboBox<>(new String[]{"Xe máy", "Ô tô"});
    private final JTabbedPane tabs = new JTabbedPane();

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); } catch (Exception ignored) { }
            ParkingApp app = new ParkingApp();
            app.setVisible(true);
        });
    }

    private ParkingApp() {
        super("Smart Parking | Quản lý bãi đỗ xe");
        try { initializeDatabase(); }
        catch (Exception e) {
            JOptionPane.showMessageDialog(null, "Không kết nối được SQL Server. Hãy tạo database theo README, bật TCP/IP và kiểm tra PARKING_DB_URL, PARKING_DB_USER, PARKING_DB_PASSWORD.\n\nChi tiết: " + e.getMessage(), "Lỗi cơ sở dữ liệu", JOptionPane.ERROR_MESSAGE);
            dispose(); return;
        }
        setDefaultCloseOperation(EXIT_ON_CLOSE); setSize(1100, 700); setMinimumSize(new Dimension(900, 600)); setLocationRelativeTo(null);
        setLayout(new BorderLayout()); add(header(), BorderLayout.NORTH);
        tabs.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        tabs.addTab("Tổng quan", dashboard()); tabs.addTab("Xe đang gửi", parkedPanel()); tabs.addTab("Vị trí đỗ", spotsPanel()); tabs.addTab("Lịch sử & thống kê", historyPanel()); tabs.addTab("Nhận xe", checkinPanel());
        tabs.addChangeListener(e -> refresh()); add(tabs, BorderLayout.CENTER); refresh();
    }

    private static String env(String key, String fallback) { String value = System.getenv(key); return value == null || value.isBlank() ? fallback : value; }
    private JPanel header() {
        JPanel p = new JPanel(new BorderLayout()); p.setBackground(NAVY); p.setBorder(new EmptyBorder(18, 24, 18, 24));
        JLabel title = new JLabel("<html><b style='font-size:18px'>SMART PARKING</b><br><span style='color:#cbd5e1'>Hệ thống quản lý bãi xe</span></html>"); title.setForeground(Color.WHITE); p.add(title, BorderLayout.WEST);
        JLabel date = new JLabel(LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))); date.setForeground(Color.WHITE); p.add(date, BorderLayout.EAST); return p;
    }
    private JPanel dashboard() {
        JPanel p = page(); p.setLayout(new BorderLayout(0, 18)); p.add(heading("Tổng quan bãi xe"), BorderLayout.NORTH);
        JPanel cards = new JPanel(new GridLayout(1, 4, 14, 0)); cards.setOpaque(false);
        cards.add(card("Tổng chỗ đỗ", total, BLUE)); cards.add(card("Đang sử dụng", occupied, new Color(234,88,12))); cards.add(card("Xe trong bãi", parkedCount, new Color(22,163,74))); cards.add(card("Doanh thu hôm nay", revenue, new Color(124,58,237)));
        JPanel info = new JPanel(new BorderLayout()); info.setBackground(Color.WHITE); info.setBorder(new EmptyBorder(22,22,22,22));
        JLabel rate = new JLabel("<html><b>Bảng giá tham khảo</b><br><br>Xe máy: 5.000 đ/giờ &nbsp; | &nbsp; Ô tô: 20.000 đ/giờ<br><br>Tính tròn mỗi giờ, tối thiểu 1 giờ. Bảng giá mẫu được cấu hình trong phương thức calculateFee.</html>"); rate.setFont(new Font("Segoe UI",Font.PLAIN,15)); info.add(rate);
        JPanel center = new JPanel(new BorderLayout(0,18)); center.setOpaque(false); center.add(cards,BorderLayout.NORTH); center.add(info); p.add(center);
        JButton refresh = button("Làm mới",BLUE); refresh.addActionListener(e -> refresh()); p.add(refresh,BorderLayout.SOUTH); return p;
    }
    private JPanel checkinPanel() {
        JPanel p=page(); p.add(heading("Nhận xe vào bãi"),BorderLayout.NORTH); JPanel form=new JPanel(new GridBagLayout()); form.setBackground(Color.WHITE); form.setBorder(new EmptyBorder(30,32,30,32));
        GridBagConstraints c=new GridBagConstraints(); c.insets=new Insets(10,10,10,10); c.anchor=GridBagConstraints.WEST;
        c.gridx=0;c.gridy=0;form.add(new JLabel("Biển số xe"),c);c.gridx=1;plate.setFont(new Font("Segoe UI",Font.PLAIN,16));plate.setToolTipText("Ví dụ: 59A1-12345");form.add(plate,c);
        c.gridx=0;c.gridy=1;form.add(new JLabel("Loại xe"),c);c.gridx=1;form.add(vehicleType,c);
        c.gridx=1;c.gridy=2;JButton add=button("Xác nhận nhận xe",BLUE);add.addActionListener(e->checkIn());form.add(add,c);
        c.gridy=3;JLabel hint=new JLabel("Hệ thống tự chọn chỗ trống phù hợp và ghi nhận giờ vào.");hint.setForeground(Color.GRAY);form.add(hint,c);
        JPanel wrap=new JPanel(new GridBagLayout());wrap.setOpaque(false);wrap.add(form);p.add(wrap);return p;
    }
    private JPanel parkedPanel() {
        JPanel p=page();p.add(heading("Danh sách xe đang gửi"),BorderLayout.NORTH);style(parkedTable);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT));actions.setOpaque(false);JButton out=button("Làm thủ tục lấy xe",new Color(22,163,74));out.addActionListener(e->checkOut());actions.add(out);
        JPanel center=new JPanel(new BorderLayout(0,12));center.setOpaque(false);center.add(new JScrollPane(parkedTable));center.add(actions,BorderLayout.SOUTH);p.add(center);return p;
    }
    private JPanel spotsPanel() { JPanel p=page();p.add(heading("Sơ đồ vị trí đỗ"),BorderLayout.NORTH);JTable t=new JTable(spots);style(t);p.add(new JScrollPane(t));return p; }
    private JPanel historyPanel() {
        JPanel p=page();p.add(heading("Lịch sử gửi xe và thống kê"),BorderLayout.NORTH);JTable t=new JTable(history);style(t);
        JPanel summary=new JPanel(new FlowLayout(FlowLayout.LEFT));summary.setOpaque(false);JLabel stats=new JLabel("Thống kê sẽ cập nhật khi tải dữ liệu.");stats.setFont(new Font("Segoe UI",Font.BOLD,14));summary.add(stats);
        JPanel content=new JPanel(new BorderLayout(0,12));content.setOpaque(false);content.add(new JScrollPane(t));content.add(summary,BorderLayout.SOUTH);p.add(content);return p;
    }
    private JPanel page(){JPanel p=new JPanel(new BorderLayout(0,18));p.setBackground(new Color(245,247,251));p.setBorder(new EmptyBorder(24,26,24,26));return p;}
    private JLabel heading(String s){JLabel l=new JLabel(s);l.setFont(new Font("Segoe UI",Font.BOLD,22));return l;}
    private JPanel card(String title,JLabel value,Color color){JPanel p=new JPanel(new BorderLayout(0,12));p.setBackground(Color.WHITE);p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,4,0,0,color),new EmptyBorder(18,18,18,18)));JLabel name=new JLabel(title);name.setForeground(Color.GRAY);value.setFont(new Font("Segoe UI",Font.BOLD,22));p.add(name,BorderLayout.NORTH);p.add(value);return p;}
    private JButton button(String s,Color c){JButton b=new JButton(s);b.setFont(new Font("Segoe UI",Font.BOLD,14));b.setForeground(Color.WHITE);b.setBackground(c);b.setFocusPainted(false);b.setBorder(new EmptyBorder(11,18,11,18));return b;}
    private static DefaultTableModel tableModel(String... cols){return new DefaultTableModel(cols,0){public boolean isCellEditable(int r,int c){return false;}};}
    private void style(JTable t){t.setRowHeight(32);t.setFont(new Font("Segoe UI",Font.PLAIN,13));t.getTableHeader().setFont(new Font("Segoe UI",Font.BOLD,13));t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);t.setAutoCreateRowSorter(true);}

    private Connection connect() throws SQLException { return DriverManager.getConnection(DB_URL,DB_USER,DB_PASSWORD); }
    private void initializeDatabase() throws Exception {
        Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
        try(Connection c=connect();Statement s=c.createStatement()){
            s.execute("IF OBJECT_ID('spots','U') IS NULL CREATE TABLE spots(id INT IDENTITY(1,1) PRIMARY KEY, code VARCHAR(10) NOT NULL UNIQUE, type NVARCHAR(20) NOT NULL, occupied BIT NOT NULL DEFAULT 0)");
            s.execute("IF OBJECT_ID('sessions','U') IS NULL CREATE TABLE sessions(id BIGINT IDENTITY(1,1) PRIMARY KEY, plate NVARCHAR(20) NOT NULL, type NVARCHAR(20) NOT NULL, spot_id INT NOT NULL REFERENCES spots(id), checkin DATETIME2 NOT NULL, checkout DATETIME2 NULL, fee BIGINT NOT NULL DEFAULT 0, status VARCHAR(20) NOT NULL DEFAULT 'PARKED')");
            s.execute("IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='idx_sessions_status' AND object_id=OBJECT_ID('sessions')) CREATE INDEX idx_sessions_status ON sessions(status)");
            s.execute("IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='idx_sessions_plate_status' AND object_id=OBJECT_ID('sessions')) CREATE INDEX idx_sessions_plate_status ON sessions(plate,status)");
            s.execute("IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name='idx_sessions_checkout' AND object_id=OBJECT_ID('sessions')) CREATE INDEX idx_sessions_checkout ON sessions(checkout)");
            try(ResultSet r=s.executeQuery("SELECT COUNT(*) FROM spots")){r.next();if(r.getInt(1)==0){try(PreparedStatement ins=c.prepareStatement("INSERT INTO spots(code,type) VALUES(?,?)")){for(int i=1;i<=15;i++){ins.setString(1,String.format("M%02d",i));ins.setString(2,"Xe máy");ins.addBatch();}for(int i=1;i<=5;i++){ins.setString(1,String.format("O%02d",i));ins.setString(2,"Ô tô");ins.addBatch();}ins.executeBatch();}}}
        }
    }
    private void checkIn(){
        String p=plate.getText().trim().toUpperCase(Locale.ROOT),type=(String)vehicleType.getSelectedItem();if(!p.matches("[A-Z0-9 .-]{4,15}")){error("Biển số cần có 4–15 ký tự chữ, số, dấu cách, chấm hoặc gạch ngang.");return;}
        try(Connection c=connect()){
            c.setAutoCommit(false);try{
                try(PreparedStatement q=c.prepareStatement("SELECT id FROM sessions WITH (UPDLOCK,HOLDLOCK) WHERE plate=? AND status='PARKED'")){q.setString(1,p);try(ResultSet r=q.executeQuery()){if(r.next())throw new IllegalArgumentException("Xe này đã ở trong bãi.");}}
                int spotId;String spot;
                try(PreparedStatement q=c.prepareStatement("SELECT TOP (1) id,code FROM spots WITH (UPDLOCK,ROWLOCK) WHERE type=? AND occupied=0 ORDER BY code")){q.setString(1,type);try(ResultSet r=q.executeQuery()){if(!r.next())throw new IllegalStateException("Bãi đã hết chỗ cho "+type.toLowerCase()+".");spotId=r.getInt(1);spot=r.getString(2);}}
                try(PreparedStatement q=c.prepareStatement("UPDATE spots SET occupied=1 WHERE id=? AND occupied=0")){q.setInt(1,spotId);if(q.executeUpdate()!=1)throw new IllegalStateException("Vị trí vừa được sử dụng, vui lòng thử lại.");}
                try(PreparedStatement q=c.prepareStatement("INSERT INTO sessions(plate,type,spot_id,checkin) VALUES(?,?,?,?)")){q.setString(1,p);q.setString(2,type);q.setInt(3,spotId);q.setTimestamp(4,Timestamp.valueOf(LocalDateTime.now()));q.executeUpdate();}
                c.commit();plate.setText("");JOptionPane.showMessageDialog(this,"Đã nhận xe "+p+" tại vị trí "+spot+".");refresh();tabs.setSelectedIndex(1);
            }catch(Exception e){c.rollback();throw e;}finally{c.setAutoCommit(true);}
        }catch(Exception e){error(e.getMessage());}
    }
    private void checkOut(){
        int vr=parkedTable.getSelectedRow();if(vr<0){error("Chọn xe cần lấy trong danh sách trước.");return;}int row=parkedTable.convertRowIndexToModel(vr),id=(int)parked.getValueAt(row,0);String p=String.valueOf(parked.getValueAt(row,1));
        if(JOptionPane.showConfirmDialog(this,"Làm thủ tục lấy xe "+p+"?","Xác nhận",JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION)return;
        try(Connection c=connect()){c.setAutoCommit(false);try{
            LocalDateTime in;String type;int spot;
            try(PreparedStatement q=c.prepareStatement("SELECT checkin,type,spot_id FROM sessions WITH (UPDLOCK,ROWLOCK) WHERE id=? AND status='PARKED'")){q.setInt(1,id);try(ResultSet r=q.executeQuery()){if(!r.next())throw new IllegalStateException("Không tìm thấy lượt gửi đang hoạt động.");in=r.getTimestamp(1).toLocalDateTime();type=r.getString(2);spot=r.getInt(3);}}
            LocalDateTime out=LocalDateTime.now();long fee=calculateFee(in,out,type);
            try(PreparedStatement q=c.prepareStatement("UPDATE sessions SET checkout=?,fee=?,status='COMPLETED' WHERE id=? AND status='PARKED'")){q.setTimestamp(1,Timestamp.valueOf(out));q.setLong(2,fee);q.setInt(3,id);if(q.executeUpdate()!=1)throw new IllegalStateException("Lượt gửi đã được xử lý.");}
            try(PreparedStatement q=c.prepareStatement("UPDATE spots SET occupied=0 WHERE id=?")){q.setInt(1,spot);q.executeUpdate();}
            c.commit();JOptionPane.showMessageDialog(this,"Đã hoàn tất. Phí gửi: "+money(fee));refresh();
        }catch(Exception e){c.rollback();throw e;}finally{c.setAutoCommit(true);}}catch(Exception e){error(e.getMessage());}
    }
    /** Bảng giá mẫu: làm tròn lên từng giờ, tối thiểu một giờ. */
    static long calculateFee(LocalDateTime in,LocalDateTime out,String type){long minutes=Math.max(1,Duration.between(in,out).toMinutes());long hours=Math.max(1,(minutes+59)/60);return hours*("Ô tô".equals(type)?20000:5000);}
    private String money(long n){return String.format("%,d đ",n).replace(',','.');}
    private void refresh(){
        try(Connection c=connect()){
            try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT (SELECT COUNT(*) FROM spots),(SELECT COUNT(*) FROM spots WHERE occupied=1),(SELECT COUNT(*) FROM sessions WHERE status='PARKED'),(SELECT COALESCE(SUM(fee),0) FROM sessions WHERE status='COMPLETED' AND CONVERT(date,checkout)=CONVERT(date,GETDATE()))")){r.next();total.setText(""+r.getInt(1));occupied.setText(r.getInt(2)+" / "+r.getInt(1));parkedCount.setText(""+r.getInt(3));revenue.setText(money(r.getLong(4)));}
            parked.setRowCount(0);try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT x.id,x.plate,x.type,p.code,x.checkin FROM sessions x JOIN spots p ON p.id=x.spot_id WHERE x.status='PARKED' ORDER BY x.checkin")){while(r.next())parked.addRow(new Object[]{r.getInt(1),r.getString(2),r.getString(3),r.getString(4),r.getTimestamp(5)});}
            history.setRowCount(0);try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT x.id,x.plate,x.type,p.code,x.checkin,x.checkout,x.fee,x.status FROM sessions x JOIN spots p ON p.id=x.spot_id ORDER BY x.id DESC")){while(r.next())history.addRow(new Object[]{r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getTimestamp(5),r.getTimestamp(6)==null?"—":r.getTimestamp(6),r.getString(8).equals("COMPLETED")?money(r.getLong(7)):"—",r.getString(8).equals("PARKED")?"Đang gửi":"Đã lấy"});}
            spots.setRowCount(0);try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT p.code,p.type,p.occupied,(SELECT TOP (1) x.plate FROM sessions x WHERE x.spot_id=p.id AND x.status='PARKED') FROM spots p ORDER BY p.code")){while(r.next())spots.addRow(new Object[]{r.getString(1),r.getString(2),r.getBoolean(3)?"Đang sử dụng":"Còn trống",r.getString(4)==null?"—":r.getString(4)});}
        }catch(Exception e){error(e.getMessage());}
    }
    private void error(String s){JOptionPane.showMessageDialog(this,s==null?"Có lỗi xảy ra.":s,"Thông báo",JOptionPane.ERROR_MESSAGE);}
}
