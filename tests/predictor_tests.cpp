// 联想模块测试：predictor_tests <pinyin.bin>
#include <chrono>
#include <cstdio>
#include <string>
#include <vector>

#include "predictor.h"

using namespace wubi;

static int failed = 0, passed = 0;
#define CHECK(c) do { if (c) ++passed; else { ++failed; std::printf("FAIL %s:%d %s\n", __FILE__, __LINE__, #c); } } while (0)

static bool Has(const std::vector<std::string>& v, const std::string& s) {
  for (auto& x : v) if (x == s) return true;
  return false;
}
static void Dump(const char* ctx, const std::vector<std::string>& v) {
  std::printf("%s ->", ctx);
  for (auto& s : v) std::printf(" %s", s.c_str());
  std::printf("\n");
}

int main(int argc, char** argv) {
  if (argc < 2) { std::printf("usage: predictor_tests pinyin.bin\n"); return 2; }
  Predictor p;
  std::string err;
  auto t0 = std::chrono::steady_clock::now();
  CHECK(p.Build(argv[1], &err));
  auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count();
  std::printf("build %zu words in %lld ms %s\n", p.index_size(), (long long)ms, err.c_str());

  auto a = p.Predict("中", 20, 1); Dump("中", a);
  CHECK(Has(a, "国"));
  auto b = p.Predict("我们", 20, 1); Dump("我们", b);
  CHECK(!b.empty());
  auto c = p.Predict("今天天气", 20, 1); Dump("今天天气", c);
  auto d = p.Predict("中华人民", 20, 1); Dump("中华人民", d);
  CHECK(!p.Predict("中华", 20, 1).empty());
  // 末尾不是汉字：不联想
  CHECK(p.Predict("中，", 20, 1).empty());
  CHECK(p.Predict("abc", 20, 1).empty());
  CHECK(p.Predict("", 20, 1).empty());
  // 不重复、不超过 limit
  auto e = p.Predict("的", 10, 1); Dump("的", e);
  CHECK(e.size() <= 10);
  for (size_t i = 0; i < e.size(); ++i) for (size_t j = i + 1; j < e.size(); ++j) CHECK(e[i] != e[j]);

  // 用户习惯排最前
  p.OpenUser("");
  p.LearnPair("我们", "出去玩");
  CHECK(p.Predict("我们", 5, 1)[0] != "出去玩");   // 只打过一次不算习惯
  p.LearnPair("我们", "出去玩");
  auto f = p.Predict("我们", 5, 1); Dump("我们(学习后)", f);
  CHECK(!f.empty() && f[0] == "出去玩");
  p.LearnPair("我们", "abc");   // 非汉字不记
  { auto h = p.Predict("我们", 5, 1); CHECK(!h.empty() && h[0] == "出去玩"); }

  // 保存/读取
  Predictor q;
  std::string path = "predict_test_user.txt";
  std::remove(path.c_str());
  q.OpenUser(path);
  q.LearnPair("你好", "世界");
  q.LearnPair("你好", "世界");
  CHECK(q.SaveUser());
  Predictor r;
  r.OpenUser(path);
  auto g = r.Predict("你好", 3, 1);
  CHECK(!g.empty() && g[0] == "世界");
  std::remove(path.c_str());

  auto t1 = std::chrono::steady_clock::now();
  for (int i = 0; i < 200; ++i) p.Predict("的", 24, 1);
  auto us = std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - t1).count() / 200;
  std::printf("predict 的: %lld us\n", (long long)us);

  std::printf("%d passed, %d failed\n", passed, failed);
  return failed ? 1 : 0;
}
