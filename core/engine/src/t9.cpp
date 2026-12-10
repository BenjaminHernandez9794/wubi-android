#include "wubi/t9.h"

#include <algorithm>
#include <cmath>
#include <unordered_set>

namespace wubi {

namespace {
const char kMap[26] = {'2', '2', '2', '3', '3', '3', '4', '4', '4', '5', '5', '5', '6',
                       '6', '6', '7', '7', '7', '7', '8', '8', '8', '9', '9', '9', '9'};

bool SingleCodePoint(std::string_view s) {
  if (s.empty()) return false;
  unsigned char c = static_cast<unsigned char>(s[0]);
  size_t n = c < 0x80 ? 1 : (c >> 5) == 6 ? 2 : (c >> 4) == 14 ? 3 : 4;
  return s.size() == n;
}
}  // namespace

char T9::DigitOf(char letter) {
  if (letter >= 'a' && letter <= 'z') return kMap[letter - 'a'];
  if (letter == '\'') return '1';
  return 0;
}

std::string T9::DigitsOf(std::string_view letters) {
  std::string d;
  d.reserve(letters.size());
  for (char c : letters) d.push_back(DigitOf(c));
  return d;
}

T9::T9(const Dict* dict) {
  if (!dict) return;
  // 单字权重估计音节常用度
  for (uint32_t i = 0; i < dict->size(); ++i) {
    std::string_view aux = dict->Aux(i);
    if (aux.empty() || aux.find(' ') != std::string_view::npos) continue;
    if (!SingleCodePoint(dict->Text(i))) continue;
    double w = std::log(static_cast<double>(dict->Weight(i)) + 1.0);
    auto& f = freq_[std::string(aux)];
    f = std::max(f, w);
  }
  for (const auto& s : dict->Syllables()) freq_.emplace(s, 0.0);
  std::unordered_set<std::string> prefixes;
  for (const auto& [s, f] : freq_) {
    max_len_ = std::max(max_len_, s.size());
    full_[DigitsOf(s)].push_back(s);
    for (size_t k = 1; k < s.size(); ++k) prefixes.insert(s.substr(0, k));
  }
  for (const auto& p : prefixes) {
    if (freq_.count(p)) continue;  // 本身就是完整音节
    prefix_[DigitsOf(p)].push_back(p);
  }
  auto by_freq = [this](const std::string& a, const std::string& b) {
    auto fa = freq_.count(a) ? freq_.at(a) : 0.0, fb = freq_.count(b) ? freq_.at(b) : 0.0;
    return fa != fb ? fa > fb : a < b;
  };
  for (auto& [d, v] : full_) std::sort(v.begin(), v.end(), by_freq);
  // 前缀按“以它开头的音节里最常用的那个”排序
  std::unordered_map<std::string, double> pf;
  for (const auto& [s, f] : freq_)
    for (size_t k = 1; k < s.size(); ++k) {
      auto& x = pf[s.substr(0, k)];
      x = std::max(x, f);
    }
  for (auto& [d, v] : prefix_)
    std::sort(v.begin(), v.end(), [&pf](const std::string& a, const std::string& b) {
      return pf[a] != pf[b] ? pf[a] > pf[b] : a < b;
    });
}

std::vector<std::string> T9::Decode(std::string_view digits, std::string_view locked, size_t limit) const {
  struct State { std::string letters; double cost; };
  const size_t n = digits.size();
  const size_t start = std::min(locked.size(), n);
  // beam[i]：已解码到第 i 位的若干状态
  std::vector<std::vector<State>> beam(n + 1);
  beam[start].push_back({std::string(locked.substr(0, start)), 0.0});
  const size_t kBeam = 24;

  for (size_t i = start; i < n; ++i) {
    auto& cur = beam[i];
    if (cur.empty()) continue;
    std::sort(cur.begin(), cur.end(), [](const State& a, const State& b) { return a.cost < b.cost; });
    if (cur.size() > kBeam) cur.resize(kBeam);
    if (digits[i] == '1') {  // 分隔符
      for (const auto& st : cur) beam[i + 1].push_back({st.letters + '\'', st.cost});
      continue;
    }
    for (size_t len = 1; len <= max_len_ && i + len <= n; ++len) {
      std::string d(digits.substr(i, len));
      if (d.find('1') != std::string::npos) break;
      const bool last = i + len == n;
      // 完整音节：每个音节代价 1，减去常用度（0~约 12）的一小部分
      if (auto it = full_.find(d); it != full_.end()) {
        size_t taken = 0;
        for (const auto& s : it->second) {
          if (++taken > 6) break;
          double c = 10.0 - freq_.at(s) * 0.4;
          for (const auto& st : cur) beam[i + len].push_back({st.letters + s, st.cost + c});
        }
      }
      // 音节前缀：末段（输到一半）代价低，中间段算简拼代价高
      if (auto it = prefix_.find(d); it != prefix_.end()) {
        size_t taken = 0;
        for (const auto& p : it->second) {
          if (++taken > (last ? 4 : 2)) break;
          if (!last && len > 2) break;             // 中间的简拼只取声母（1~2 个字母）
          double c = last ? 12.0 : 25.0;
          for (const auto& st : cur) beam[i + len].push_back({st.letters + p, st.cost + c});
        }
      }
    }
  }
  auto& fin = beam[n];
  std::sort(fin.begin(), fin.end(), [](const State& a, const State& b) { return a.cost < b.cost; });
  std::vector<std::string> out;
  std::unordered_set<std::string> seen;
  for (const auto& st : fin) {
    if (st.letters.size() != n) continue;
    if (seen.insert(st.letters).second) out.push_back(st.letters);
    if (out.size() >= limit) break;
  }
  return out;
}

std::vector<std::string> T9::SyllablesAt(std::string_view digits, size_t pos, size_t limit) const {
  std::vector<std::string> out;
  while (pos < digits.size() && digits[pos] == '1') ++pos;
  if (pos >= digits.size()) return out;
  for (size_t len = std::min(max_len_, digits.size() - pos); len >= 1; --len) {
    std::string d(digits.substr(pos, len));
    if (d.find('1') != std::string::npos) continue;
    if (auto it = full_.find(d); it != full_.end())
      for (const auto& s : it->second) {
        if (s.size() == 1) continue;  // 单字母音节（a、e、o）放到后面
        out.push_back(s);
      }
  }
  // 最后是该键上的单个字母
  char d0 = digits[pos];
  for (char c = 'a'; c <= 'z'; ++c)
    if (kMap[c - 'a'] == d0) out.push_back(std::string(1, c));
  if (out.size() > limit) out.resize(limit);
  return out;
}

}  // namespace wubi
