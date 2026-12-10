package com.catalog.controller;

import java.net.URI;

import com.catalog.model.PageParams;
import com.catalog.dto.PageResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.catalog.dto.BulkJobItemResponse;
import com.catalog.dto.BulkJobRequest;
import com.catalog.dto.BulkJobResponse;
import com.catalog.service.BulkJobService;

@RestController
@RequestMapping("/api/bulk-jobs")
public class BulkJobController {

    private final BulkJobService bulkJobs;

    public BulkJobController(BulkJobService bulkJobs) {
        this.bulkJobs = bulkJobs;
    }

    @PostMapping
    public ResponseEntity<BulkJobResponse> create(@RequestBody BulkJobRequest request) {
        BulkJobResponse job = bulkJobs.create(request);
        return ResponseEntity.accepted().location(URI.create("/api/bulk-jobs/" + job.id())).body(job);
    }

    @GetMapping("/{id}")
    public BulkJobResponse get(@PathVariable long id) {
        return bulkJobs.get(id);
    }

    @GetMapping("/{id}/items")
    public PageResponse<BulkJobItemResponse> items(@PathVariable long id,
                                                   @RequestParam(required = false) String outcome,
                                                   @RequestParam(required = false) Integer page,
                                                   @RequestParam(required = false) Integer size) {
        return bulkJobs.items(id, outcome, PageParams.of(page, size, 50, 200));
    }
}
