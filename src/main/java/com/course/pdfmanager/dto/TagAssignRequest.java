package com.course.pdfmanager.dto;

import lombok.Data;

import java.util.List;

@Data
public class TagAssignRequest {

    private List<Integer> tagIds;
}
