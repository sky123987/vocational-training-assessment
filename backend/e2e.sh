#!/bin/bash
B=http://127.0.0.1:8081
P=http://127.0.0.1:5173
PASS=0; FAIL=0
cd "$(dirname "$0")"
ck(){ if [ "$2" = "$3" ]; then echo "PASS  $1 ($2)"; PASS=$((PASS+1)); else echo "FAIL  $1 (got=$2 want=$3)"; FAIL=$((FAIL+1)); fi; }
py(){ python -c "$1" 2>/dev/null; }

c=$(curl -s -o e2e_h.json -w "%{http_code}" $B/api/health)
ck "后端 /api/health 200" "$c" 200
st=$(py "import json;print(json.load(open('e2e_h.json',encoding='utf-8'))['status'])")
ck "health.status=ok" "$st" ok

c=$(curl -s -o e2e_ph.json -w "%{http_code}" $P/api/health)
ck "前端代理 /api/health 200" "$c" 200

SFX=$(date +%s); SFX=${SFX: -6}
UN=stu$SFX; SN=T$SFX
c=$(curl -s -o e2e_reg.json -w "%{http_code}" -X POST $B/api/auth/register -H "Content-Type: application/json" \
  -d "{\"username\":\"$UN\",\"password\":\"Test1234\",\"name\":\"测试学生$SFX\",\"studentNo\":\"$SN\",\"className\":\"测试班\"}")
ck "注册新学生 201" "$c" 201
[ "$c" != "201" ] && { echo "  reg body: $(cat e2e_reg.json)"; }
STU=$(py "import json;print(json.load(open('e2e_reg.json',encoding='utf-8')).get('token',''))")

c=$(curl -s -o /dev/null -w "%{http_code}" -X POST $B/api/auth/register -H "Content-Type: application/json" \
  -d "{\"username\":\"$UN\",\"password\":\"Test1234\",\"name\":\"x\",\"studentNo\":\"Z$SFX\",\"className\":\"\"}")
ck "重复用户名 409" "$c" 409

c=$(curl -s -o /dev/null -w "%{http_code}" -X POST $B/api/auth/register -H "Content-Type: application/json" \
  -d "{\"username\":\"w$SFX\",\"password\":\"12345678\",\"name\":\"x\",\"studentNo\":\"W$SFX\",\"className\":\"\"}")
ck "弱密码 400" "$c" 400

c=$(curl -s -o e2e_subs.json -w "%{http_code}" -H "Authorization: Bearer $STU" $B/api/submissions)
n=$(py "import json;print(len(json.load(open('e2e_subs.json',encoding='utf-8'))))")
ck "新学生提交为空" "$n" 0

curl -s -o e2e_tasks.json -H "Authorization: Bearer $STU" $B/api/tasks
WID=$(py "import json;ts=json.load(open('e2e_tasks.json',encoding='utf-8'));w=[t for t in ts if t['code']=='WEB-101'];print((w[0] if w else ts[0])['id'])")
echo "  WEB-101 taskId=$WID"

c=$(curl -s -o e2e_sub.json -w "%{http_code}" -X POST $B/api/tasks/$WID/submissions \
  -H "Authorization: Bearer $STU" -H "Content-Type: application/json" \
  -d "{\"repoUrl\":\"https://codearts.example.com/e2e/repo\",\"commitId\":\"e2e001\"}")
ck "创建提交 201" "$c" 201
SID=$(py "import json;print(json.load(open('e2e_sub.json',encoding='utf-8'))['id'])")
echo "  submissionId=$SID"

ST=queued
for i in $(seq 1 15); do
  sleep 1.4
  curl -s -o e2e_d.json -H "Authorization: Bearer $STU" $B/api/submissions/$SID
  ST=$(py "import json;print(json.load(open('e2e_d.json',encoding='utf-8')).get('status',''))")
  if [ "$ST" = "SCORED" ] || [ "$ST" = "REVIEWED" ]; then break; fi
done
ck "评测完成变为 SCORED" "$ST" "SCORED"
ITEMS=$(py "import json;print(len(json.load(open('e2e_d.json',encoding='utf-8')).get('scoreItems',[])))")
TOT=$(py "import json;print(json.load(open('e2e_d.json',encoding='utf-8')).get('totalScore'))")
if [ "$ITEMS" -gt 0 ] 2>/dev/null; then echo "PASS  生成逐项证据 ($ITEMS 项)"; PASS=$((PASS+1)); else echo "FAIL  生成逐项证据"; FAIL=$((FAIL+1)); fi
echo "  totalScore=$TOT"

c=$(curl -s -o /dev/null -w "%{http_code}" -X POST $B/api/submissions/$SID/review \
  -H "Authorization: Bearer $STU" -H "Content-Type: application/json" -d '{"adjustments":[],"comment":"x"}')
ck "学生复核被拒 403" "$c" 403

curl -s -o e2e_tlogin.json -X POST $B/api/auth/login -H "Content-Type: application/json" \
  -d '{"username":"zhoumin","password":"Teacher@123"}'
TT=$(py "import json;print(json.load(open('e2e_tlogin.json',encoding='utf-8')).get('token',''))")

py "import json;d=json.load(open('e2e_d.json',encoding='utf-8'));adj=[{'itemId':it['id'],'score':it['maxScore'],'comment':'复核调至满分'} for it in d['scoreItems'][:2]];print(json.dumps({'adjustments':adj,'comment':'整体完成度较高，予以确认。'}))" > e2e_review.json
c=$(curl -s -o e2e_rv.json -w "%{http_code}" -X POST $B/api/submissions/$SID/review \
  -H "Authorization: Bearer $TT" -H "Content-Type: application/json" -d @e2e_review.json)
ck "教师复核 200" "$c" 200
RST=$(py "import json;print(json.load(open('e2e_rv.json',encoding='utf-8')).get('status',''))")
ck "状态变为 REVIEWED" "$RST" REVIEWED
FS=$(py "import json;print(json.load(open('e2e_rv.json',encoding='utf-8')).get('finalScore'))")
RVN=$(py "import json;print(json.load(open('e2e_rv.json',encoding='utf-8')).get('reviewerName',''))")
echo "  finalScore=$FS reviewer=$RVN"
ck "reviewer 来自 Token(周敏)" "$RVN" "周敏"
if [ "$FS" != "None" ] && [ -n "$FS" ]; then echo "PASS  写入 finalScore ($FS)"; PASS=$((PASS+1)); else echo "FAIL  写入 finalScore"; FAIL=$((FAIL+1)); fi

c=$(curl -s -o e2e_d2.json -w "%{http_code}" -H "Authorization: Bearer $STU" $B/api/submissions/$SID)
FS2=$(py "import json;print(json.load(open('e2e_d2.json',encoding='utf-8')).get('finalScore'))")
if [ "$FS2" != "None" ] && [ -n "$FS2" ]; then echo "PASS  学生可见最终成绩 ($FS2)"; PASS=$((PASS+1)); else echo "FAIL  学生可见最终成绩"; FAIL=$((FAIL+1)); fi

curl -s -o e2e_all.json -H "Authorization: Bearer $TT" $B/api/submissions
OID=$(py "import json;d=json.load(open('e2e_all.json',encoding='utf-8'));print(next(x['id'] for x in d if x['studentNo']!='$SN'))")
c=$(curl -s -o /dev/null -w "%{http_code}" -H "Authorization: Bearer $STU" $B/api/submissions/$OID)
ck "学生访问他人提交 403" "$c" 403

c=$(curl -s -o /dev/null -w "%{http_code}" $B/api/submissions)
ck "无 Token 401" "$c" 401

c=$(curl -s -o /dev/null -w "%{http_code}" -X POST $B/api/auth/login -H "Content-Type: application/json" -d '{"username":"zhoumin","password":"badpass1"}')
ck "错误密码 401" "$c" 401

c=$(curl -s -o /dev/null -w "%{http_code}" -H "Authorization: Bearer $STU" $B/api/auth/me)
ck "GET /api/auth/me 200" "$c" 200

echo ""
echo "E2E SUMMARY: PASS=$PASS FAIL=$FAIL"
[ "$FAIL" -eq 0 ] && echo "ALL PASS" || echo "SOME FAILED"