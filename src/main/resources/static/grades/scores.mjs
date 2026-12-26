const hundredths = n => Math.round(Number(n) * 100);
const points = g => g.items.reduce((sum,i) => sum + hundredths(i.points),0);
const percent = (n,max) => Math.round(n*1000/max)/10;
const scored = g => g.totalScore != null && g.items.length > 0 &&
  g.items.every(i => i.score != null && i.points > 0);

export function analyse(grades) {
  const papers = grades.filter(scored);
  if (!papers.length) return {count:0,questions:[],bins:[]};
  const bins = ['低于 60%','60% 至不足 70%','70% 至不足 80%','80% 至不足 90%','90% 至 100%']
    .map(label => ({label,ids:[]}));
  const questions = new Map();
  for (const grade of papers) {
    // 先按整数分值比较，再把百分数四舍五入用于显示，避免临界分数归错组。
    const max = points(grade);
    const earned = hundredths(grade.totalScore);
    const index = [60,70,80,90,101].findIndex(limit => earned*100 < limit*max);
    bins[index].ids.push(grade.attemptId);
    for (const i of grade.items) {
      if (!questions.has(i.positionNo)) {
        questions.set(i.positionNo,{number:i.positionNo,type:i.type,content:i.content,earned:0,max:0,points:i.points});
      }
      const q = questions.get(i.positionNo);
      q.earned += hundredths(i.score);
      q.max += hundredths(i.points);
    }
  }
  return {count:papers.length,bins,questions:[...questions.values()].map(q => ({
    ...q,percent:percent(q.earned,q.max),mean:Math.round(q.earned/papers.length)/100
  }))};
}

export function recentResults(grades) {
  return grades.filter(g => g.publishedAt && scored(g)).sort((a,b) =>
    Date.parse(a.publishedAt)-Date.parse(b.publishedAt) ||
    Date.parse(a.submittedAt)-Date.parse(b.submittedAt) || a.attemptId-b.attemptId
  ).slice(-8).map(g => ({
    ...g,percent:percent(hundredths(g.totalScore),points(g)),max:points(g)/100
  }));
}
