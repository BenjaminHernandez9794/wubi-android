// 联想（安卓端独有，不在 core/ 里）：上屏一个词后，猜接下来的字词。
//
// 词语来源：
//  1. 拼音词库里以“刚上屏的文字（末尾 1~4 个字）”开头的更长的词，取剩下的部分，按词频排序；
//  2. 用户自己打过的连续两段（如先打“我们”再打“出去”，记成“我们出去”），排在词库结果前面。
//
// 用自己的一份 Dict（独立内存映射），不碰 Engine，可以在后台线程 Build。
#pragma once

#include <cstdint>
#include <map>
#include <string>
#include <vector>

#include "wubi/dict.h"

namespace wubi {

class Predictor {
 public:
  // 加载拼音词库并建“按文字排序”的索引（几十万条，手机上约 1 秒，放后台线程）
  bool Build(const std::string& pinyin_bin, std::string* error);
  bool ready() const { return !index_.empty(); }

  // context：刚上屏的文字。返回最多 limit 条接续文字。charset：0 GB2312 / 1 GBK / 2 全部
  std::vector<std::string> Predict(const std::string& context, int limit, int charset) const;

  // 用户习惯：记下“前一段 + 这一段”（各取末尾/开头最多 4 个汉字）
  void LearnPair(const std::string& prev, const std::string& next);
  bool OpenUser(const std::string& path);   // 文件不存在视为空
  bool SaveUser();

  // 供测试
  size_t index_size() const { return index_.size(); }

 private:
  Dict dict_;
  std::vector<uint32_t> index_;              // 按文字排序、去重后的记录号（只含 >=2 个字的词）
  std::map<std::string, uint32_t> user_;     // 用户短语 -> 次数
  std::string user_path_;
  bool user_dirty_ = false;
};

// UTF-8 工具
std::vector<std::string> SplitUtf8(const std::string& s);
bool IsHan(const std::string& ch);

}  // namespace wubi
