// 9 键拼音：把数字串（2-9，1 = 分隔符）解码成若干个可能的拼音字母串。
// 字母串与数字串逐位对应（长度相同，1 对应 '），这样候选“消耗了几位输入”在两边一致。
#pragma once

#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>

#include "wubi/dict.h"

namespace wubi {

class T9 {
 public:
  // dict：拼音词典（取音节表，并用单字权重估计音节常用度）
  explicit T9(const Dict* dict);

  static char DigitOf(char letter);          // a-z -> '2'..'9'，' -> '1'
  static std::string DigitsOf(std::string_view letters);

  // 解码：返回代价最低的至多 limit 个字母串（不重复），locked 为已锁定的字母前缀
  std::vector<std::string> Decode(std::string_view digits, std::string_view locked, size_t limit = 8) const;

  // 音节栏：从 digits 的第 pos 位开始能拼出的音节（完整音节按长度、常用度降序，最后是单个字母）
  std::vector<std::string> SyllablesAt(std::string_view digits, size_t pos, size_t limit = 24) const;

  bool IsSyllable(const std::string& s) const { return freq_.count(s) > 0; }

 private:
  struct Option { std::string letters; bool full; };
  // 数字串 -> 完整音节；数字串 -> 音节前缀（不含完整音节本身）
  std::unordered_map<std::string, std::vector<std::string>> full_;
  std::unordered_map<std::string, std::vector<std::string>> prefix_;
  std::unordered_map<std::string, double> freq_;  // 音节 -> log(权重+1)
  size_t max_len_ = 6;
};

}  // namespace wubi
