package vn.edu.parking.service;

import vn.edu.parking.dao.AuditLogDao;
import vn.edu.parking.dao.UserDao;
import vn.edu.parking.model.UserAccount;
import vn.edu.parking.model.UserRole;
import vn.edu.parking.util.PasswordUtil;

import java.sql.SQLException;
import java.util.List;

/**
 * Xử lý đăng nhập, phân quyền và quản lý tài khoản người dùng.
 */
public class AuthService {
    private final UserDao userDao;
    private final AuditLogDao auditLogDao;
    private UserAccount currentUser;

    public AuthService(UserDao userDao, AuditLogDao auditLogDao) {
        this.userDao = userDao;
        this.auditLogDao = auditLogDao;
    }

    public UserAccount login(String username, String password) throws SQLException {
        if (username == null || username.isBlank() || password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng nhập đầy đủ tên đăng nhập và mật khẩu.");
        }
        UserAccount user = userDao.findByUsername(username);
        if (user == null || !PasswordUtil.verify(password, user.getPasswordHash())) {
            throw new IllegalArgumentException("Sai tên đăng nhập hoặc mật khẩu.");
        }
        if (!user.isActive()) {
            throw new IllegalStateException("Tài khoản đã bị khóa. Vui lòng liên hệ Quản trị viên.");
        }
        this.currentUser = user;
        auditLogDao.log(user.getUsername(), "LOGIN", "Đăng nhập hệ thống (" + user.getRole().getLabel() + ")");
        return user;
    }

    public void logout() {
        if (currentUser != null) {
            auditLogDao.log(currentUser.getUsername(), "LOGOUT", "Đăng xuất hệ thống");
            currentUser = null;
        }
    }

    public UserAccount getCurrentUser() {
        return currentUser;
    }

    public String getCurrentUsername() {
        return currentUser != null ? currentUser.getUsername() : "system";
    }

    public boolean isAdmin() {
        return currentUser != null && currentUser.getRole() == UserRole.ADMIN;
    }

    public List<UserAccount> listUsers() throws SQLException {
        return userDao.findAll();
    }

    public void createUser(String username, String rawPassword, String fullName, UserRole role) throws SQLException {
        if (username == null || !username.trim().matches("[a-zA-Z0-9._-]{3,30}")) {
            throw new IllegalArgumentException("Tên đăng nhập phải gồm 3–30 ký tự chữ, số hoặc '.', '_', '-'.");
        }
        if (rawPassword == null || rawPassword.length() < 4) {
            throw new IllegalArgumentException("Mật khẩu phải có ít nhất 4 ký tự.");
        }
        if (fullName == null || fullName.isBlank()) {
            throw new IllegalArgumentException("Họ tên không được để trống.");
        }
        if (userDao.findByUsername(username) != null) {
            throw new IllegalArgumentException("Tên đăng nhập đã tồn tại.");
        }
        userDao.createUser(username, PasswordUtil.hash(rawPassword), fullName, role);
        auditLogDao.log(getCurrentUsername(), "CREATE_USER", "Tạo tài khoản " + username.trim() + " (" + role.name() + ")");
    }

    public void updateRoleAndStatus(int userId, String targetUsername, UserRole role, boolean active) throws SQLException {
        if (currentUser != null && currentUser.getId() == userId && !active) {
            throw new IllegalStateException("Không thể tự khóa tài khoản đang đăng nhập.");
        }
        userDao.updateRoleAndStatus(userId, role, active);
        auditLogDao.log(getCurrentUsername(), "UPDATE_USER",
                "Cập nhật tài khoản " + targetUsername + " -> Quyền: " + role.name() + ", Kích hoạt: " + active);
    }

    public void resetPassword(int userId, String targetUsername, String newPassword) throws SQLException {
        if (newPassword == null || newPassword.length() < 4) {
            throw new IllegalArgumentException("Mật khẩu mới phải có ít nhất 4 ký tự.");
        }
        userDao.updatePassword(userId, PasswordUtil.hash(newPassword));
        auditLogDao.log(getCurrentUsername(), "RESET_PASSWORD", "Đặt lại mật khẩu cho tài khoản " + targetUsername);
    }

    public void changeOwnPassword(String oldPassword, String newPassword) throws SQLException {
        if (currentUser == null) {
            throw new IllegalStateException("Bạn chưa đăng nhập.");
        }
        if (oldPassword == null || !PasswordUtil.verify(oldPassword, currentUser.getPasswordHash())) {
            throw new IllegalArgumentException("Mật khẩu hiện tại không đúng.");
        }
        if (newPassword == null || newPassword.length() < 4) {
            throw new IllegalArgumentException("Mật khẩu mới phải có ít nhất 4 ký tự.");
        }
        String newHash = PasswordUtil.hash(newPassword);
        userDao.updatePassword(currentUser.getId(), newHash);
        currentUser.setPasswordHash(newHash);
        auditLogDao.log(currentUser.getUsername(), "CHANGE_PASSWORD", "Người dùng tự đổi mật khẩu cá nhân");
    }
}
