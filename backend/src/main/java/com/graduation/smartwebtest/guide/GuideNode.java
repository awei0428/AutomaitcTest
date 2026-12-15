package com.graduation.smartwebtest.guide;

import com.graduation.smartwebtest.casework.CaseCoverage;
import com.graduation.smartwebtest.casework.CaseDataSet;
import com.graduation.smartwebtest.casework.CaseTestData;
import com.graduation.smartwebtest.casework.TestStep;
import java.util.List;

/** 向导中的一个步骤（对应一条用例），携带测试人员需要的数据。 */
public record GuideNode(
    int seq,
    String caseId,
    String title,
    String status,
    CaseCoverage coverage,
    String pagePath,
    String requirementText,
    List<TestStep> steps,
    List<CaseTestData> testData,
    List<CaseDataSet> dataSets
) {}
