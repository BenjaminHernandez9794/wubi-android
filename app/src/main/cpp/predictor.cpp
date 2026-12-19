#include "predictor.h"

#include <algorithm>
#include <fstream>
#include <sstream>
#include <string_view>
#include <unordered_set>
#include <cstdio>
#include <cstdlib>

namespace wubi {

std::vector<std::string> SplitUtf8(const std::string& s) {
  std::vector<std::string> out;
  for (size_t i = 0; i < s.size();) {
    unsigned char c = static_cast<unsigned char>(s[i]);
    size_t n = c < 0x80 ? 1 : (c >> 5) == 6 ? 2 : (c >> 4) == 14 ? 3 : (c >> 3) == 30 ? 4 : 1;
    if (i + n > s.size()) n = s.size() - i;
    out.push_back(s.substr(i, n));
    i += n;
  }
  return out;
}

bool IsHan(const std::string& ch) {
  if (ch.size() < 3) return false;
  const auto* p = reinterpret_cast<const unsigned char*>(ch.data());
  uint32_t cp;
  if (ch.size() == 3) cp = ((p[0] & 0x0F) << 12) | ((p[1] & 0x3F) << 6) | (p[2] & 0x3F);
  else cp = ((p[0] & 0x07) << 18) | ((p[1] & 0x3F) << 12) | ((p[2] & 0x3F) << 6) | (p[3] & 0x3F);
  return (cp >= 0x3400 && cp <= 0x9FFF) || (cp >= 0xF900 && cp <= 0xFAFF) || (cp >= 0x20000 && cp <= 0x3134F);
}

namespace {

size_t CharCount(std::string_view s) {
  size_t n = 0;
  for (unsigned char c : s) if ((c & 0xC0) != 0x80) ++n;
  return n;
}

// 末尾连续的汉字（最多 max 个）
std::vector<std::string> HanTail(const std::string& s, size_t max) {
  auto chars = SplitUtf8(s);
  std::vector<std::string> tail;
  for (size_t i = chars.size(); i > 0 && tail.size() < max; --i) {
    if (!IsHan(chars[i - 1])) break;
    tail.insert(tail.begin(), chars[i - 1]);
  }
  return tail;
}

std::vector<std::string> HanHead(const std::string& s, size_t max) {
  std::vector<std::string> head;
  for (auto& c : SplitUtf8(s)) {
    if (!IsHan(c) || head.size() >= max) break;
    head.push_back(c);
  }
  return head;
}

std::string Join(const std::vector<std::string>& v, size_t from = 0) {
  std::string s;
  for (size_t i = from; i < v.size(); ++i) s += v[i];
  return s;
}

constexpr size_t kMaxContext = 4;    // 往前看几个字
constexpr size_t kMaxRest = 4;       // 联想出的文字最长几个字
constexpr size_t kMaxScan = 60000;   // 单个前缀最多扫多少条（“的”“一”这类字开头的词很多）
constexpr size_t kMaxUser = 5000;
constexpr uint32_t kUserMin = 2;   // 连着打过至少 2 次才算习惯，排到词库前面

struct Scored {
  std::string text;
  uint64_t score;
};

bool ScoredGreater(const Scored& a, const Scored& b) {
  return a.score != b.score ? a.score > b.score : a.text < b.text;
}

}  // namespace

bool Predictor::Build(const std::string& pinyin_bin, std::string* error) {
  index_.clear();
  if (!dict_.Load(pinyin_bin, error)) return false;
  struct Item { uint32_t id; uint32_t weight; };
  std::vector<Item> items;
  items.reserve(dict_.size() / 2);
  for (uint32_t i = 0; i < dict_.size(); ++i) {
    auto t = dict_.Text(i);
    if (t.size() < 6) continue;  // 至少 2 个汉字（UTF-8 每字 3 字节）
    items.push_back({i, dict_.Weight(i)});
  }
  const Dict& d = dict_;
  std::sort(items.begin(), items.end(), [&d](const Item& a, const Item& b) {
    int c = d.Text(a.id).compare(d.Text(b.id));
    return c != 0 ? c < 0 : a.weight > b.weight;
  });
  index_.reserve(items.size());
  std::string_view last;
  for (auto& it : items) {
    auto t = dict_.Text(it.id);
    if (!index_.empty() && t == last) continue;  // 多音词：同一文字保留权重最大的一条
    index_.push_back(it.id);
    last = t;
  }
  index_.shrink_to_fit();
  if (index_.empty() && error) *error = "no words";
  return !index_.empty();
}

std::vector<std::string> Predictor::Predict(const std::string& context, int limit, int charset) const {
  std::vector<std::string> out;
  if (limit <= 0) return out;
  const std::vector<std::string> tail = HanTail(context, kMaxContext);
  if (tail.empty()) return out;
  std::unordered_set<std::string> seen;
  const size_t want = static_cast<size_t>(limit);

  // 从长到短用上文的末尾 k 个字去匹配；长的更贴切。长的有结果就不再退到更短（更泛）的上文。
  for (size_t k = tail.size(); k > 0 && out.empty(); --k) {
    const std::string prefix = Join(tail, tail.size() - k);
    std::vector<Scored> found;
    for (auto it = user_.lower_bound(prefix); it != user_.end(); ++it) {
      if (it->first.compare(0, prefix.size(), prefix) != 0) break;
      if (it->first.size() <= prefix.size() || it->second < kUserMin) continue;
      found.push_back(Scored{it->first.substr(prefix.size()), (uint64_t{1} << 40) + it->second});
    }
    if (ready()) {
      size_t lo = 0, hi = index_.size();
      while (lo < hi) {
        size_t mid = lo + (hi - lo) / 2;
        if (dict_.Text(index_[mid]).compare(prefix) < 0) lo = mid + 1; else hi = mid;
      }
      for (size_t i = lo, n = 0; i < index_.size() && n < kMaxScan; ++i, ++n) {
        const uint32_t id = index_[i];
        std::string_view t = dict_.Text(id);
        if (t.size() < prefix.size() || t.substr(0, prefix.size()) != prefix) break;
        if (t.size() == prefix.size()) continue;
        if (static_cast<int>(dict_.CharsetOf(id)) > charset) continue;
        std::string_view rest = t.substr(prefix.size());
        if (CharCount(rest) > kMaxRest) continue;
        found.push_back(Scored{std::string(rest), dict_.Weight(id)});
      }
    }
    std::sort(found.begin(), found.end(), ScoredGreater);
    for (size_t i = 0; i < found.size() && out.size() < want; ++i) {
      if (seen.insert(found[i].text).second) out.push_back(found[i].text);
    }
  }
  return out;
}

void Predictor::LearnPair(const std::string& prev, const std::string& next) {
  auto a = HanTail(prev, kMaxContext);
  auto b = HanHead(next, kMaxRest);
  if (a.empty() || b.empty() || HanHead(next, 99).size() != SplitUtf8(next).size()) return;
  std::string phrase = Join(a) + Join(b);
  ++user_[phrase];
  user_dirty_ = true;
  if (user_.size() > kMaxUser) {
    // 删掉一半次数最少的
    std::vector<uint32_t> counts;
    for (auto& kv : user_) counts.push_back(kv.second);
    std::nth_element(counts.begin(), counts.begin() + counts.size() / 2, counts.end());
    uint32_t cut = counts[counts.size() / 2];
    for (auto it = user_.begin(); it != user_.end();) {
      if (it->second <= cut && it->first != phrase) it = user_.erase(it); else ++it;
    }
  }
}

bool Predictor::OpenUser(const std::string& path) {
  user_path_ = path;
  user_.clear();
  if (path.empty()) return true;  // 只在内存里
  std::ifstream in(path, std::ios::binary);
  if (!in) return true;
  std::string line;
  while (std::getline(in, line)) {
    auto tab = line.find('\t');
    if (line.empty() || line[0] == '#' || tab == std::string::npos) continue;
    uint32_t n = static_cast<uint32_t>(std::strtoul(line.c_str() + tab + 1, nullptr, 10));
    if (n > 0) user_[line.substr(0, tab)] = n;
  }
  return true;
}

bool Predictor::SaveUser() {
  if (!user_dirty_ || user_path_.empty()) return true;
  std::string tmp = user_path_ + ".tmp";
  {
    std::ofstream out(tmp, std::ios::binary | std::ios::trunc);
    if (!out) return false;
    out << "# WubiIME predict v1\n";
    for (auto& kv : user_) out << kv.first << '\t' << kv.second << '\n';
    if (!out) return false;
  }
  if (std::rename(tmp.c_str(), user_path_.c_str()) != 0) return false;
  user_dirty_ = false;
  return true;
}

}  // namespace wubi
