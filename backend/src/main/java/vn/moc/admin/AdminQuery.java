package vn.moc.admin;

import vn.moc.common.ApiException;

final class AdminQuery {
  private AdminQuery() {}

  static int offset(int page) {
    if (page < 0 || page > 10000) throw ApiException.bad("Trang không hợp lệ");
    return page * 25;
  }

  static String search(String term) {
    if (term.length() > 100) throw ApiException.bad("Từ khóa tối đa 100 ký tự");
    return "%" + term.trim().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
  }
}
