export interface paths {
    "/api/v1/xero/attempts/{attemptId}/connection": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        /** Confirm a freshly discovered organisation for the attempt's entity */
        put: operations["confirmXeroConnection"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/vwork-connection": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read vWork connection status */
        get: operations["getVworkConnection"];
        /** Connect or replace the vWork key (Director only) */
        put: operations["connectVwork"];
        post?: never;
        /** Disconnect vWork (Director only) */
        delete: operations["disconnectVwork"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/{id}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read a request with its linked records */
        get: operations["getServiceRequest"];
        /** Create with version -1 or update with the current version */
        put: operations["saveServiceRequest"];
        post?: never;
        /** Hide a request that has no linked work, keeping its history */
        delete: operations["deleteServiceRequest"];
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/{id}/quote-preparations/{entryId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        /** Save a visit's quote details; never writes to Xero */
        put: operations["saveServiceRequestQuotePreparation"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/settings": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read request settings and assignable staff for an entity */
        get: operations["getServiceRequestSettings"];
        /** Set the overdue threshold and Xero short code (Director) */
        put: operations["updateServiceRequestSettings"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling/{id}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read a local schedule entry */
        get: operations["getScheduleEntry"];
        /** Create with version -1 or update with current version; conflict acknowledgement is revalidated transactionally */
        put: operations["saveScheduleEntry"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling/{id}/quote-preparation": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read the quote details saved for a visit */
        get: operations["getVisitQuotePreparation"];
        /** Save the quote details of a completed visit; never writes to Xero */
        put: operations["saveVisitQuotePreparation"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/permissions": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["getPermissionMatrix"];
        put: operations["updatePermissionMatrix"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/work-items/{itemId}/quote-document": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read a quote and its lines from Xero */
        get: operations["getQuoteDocument"];
        /** Change the lines and expiry date of a draft quote in Xero */
        put: operations["saveQuoteDocument"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-workers": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List employee to vWork worker mappings for a Director */
        get: operations["dispatchWorkers"];
        /** Map one employee to a vWork ID or clear with null */
        put: operations["saveDispatchWorker"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-templates": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read an entity's vWork template assignments */
        get: operations["listEntityVworkTemplates"];
        /** Replace an entity's vWork templates (Director only) */
        put: operations["updateEntityVworkTemplates"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-job-type-templates": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read the vWork templates used for breakdown and maintenance bookings */
        get: operations["getVworkJobTypeTemplates"];
        /** Choose the vWork templates for breakdown and maintenance bookings (Director only) */
        put: operations["updateVworkJobTypeTemplates"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-groups": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read the vWork groups mapped to an entity */
        get: operations["listEntityVworkGroups"];
        /** Replace the vWork groups mapped to an entity (Director only) */
        put: operations["updateEntityVworkGroups"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/invoices/{invoiceId}/assignment": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        /** Assign or unassign a verified sales invoice; Director or Financial Admin only */
        put: operations["assignSalesInvoice"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/green-line/settings": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read workflow status and Director settings for an entity */
        get: operations["getGreenLineSettings"];
        /** Update an entity's workflow settings (Director only) */
        put: operations["updateGreenLineSettings"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/transactions/{source}/{sourceId}/note": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put: operations["saveForecastTransactionNote"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/periods/{month}/opening-balance": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["getForecastOpeningBalance"];
        put: operations["saveForecastOpeningBalance"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/grid/highlight": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put: operations["saveForecastGridHighlight"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/grid/amount": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put: operations["saveForecastGridAmount"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/documents/{id}/splits": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put: operations["splitForecastDocument"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/documents/{id}/adjustment": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put: operations["adjustForecastDocument"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/company-note": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put: operations["saveForecastCompanyNote"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/calendar-colour": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        /** Set or clear an entity's schedule colour (Director only) */
        put: operations["setEntityCalendarColour"];
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/users": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List staff including inactive accounts (Director only) */
        get: operations["listUsers"];
        put?: never;
        /** Provision a registered staff account (Director only) */
        post: operations["createUser"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/{id}/xero-contact": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Create the customer in Xero on demand, searching Xero first */
        post: operations["createServiceRequestXeroContact"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/{id}/xero-contact/resolve": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** After creating a request, link the matching Xero contact or create it; a Xero problem is reported, not raised */
        post: operations["resolveServiceRequestXeroContact"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/{id}/unlink": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Remove a record from the request */
        post: operations["unlinkServiceRequestRecord"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/{id}/reopen": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Reopen a closed request */
        post: operations["reopenServiceRequest"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/{id}/links": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Link a same-entity appointment, quote or job */
        post: operations["linkServiceRequestRecord"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/{id}/draft-quote": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Create a draft Xero quote from the request */
        post: operations["createServiceRequestDraftQuote"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/{id}/close": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Close with a reason and note */
        post: operations["closeServiceRequest"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/{id}/assignee": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Change who the request is with */
        post: operations["assignServiceRequest"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling/{id}/vwork-job": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Create the vWork job of a saved breakdown or maintenance booking that has none; an unconfirmed earlier attempt is looked up first */
        post: operations["createScheduledVworkJob"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling/{id}/quote": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Link a current same-entity quote and complete the preparation task */
        post: operations["linkAppointmentQuote"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling/{id}/complete": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Complete visit and atomically create one quote preparation task */
        post: operations["completeQuotingAppointment"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling/{id}/cancel": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Cancel the commitment and task; retain the operational job and history */
        post: operations["cancelScheduleEntry"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling/contacts/resolve": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Read and cache a selected same-entity contact's typed addresses and details; no provider mutation */
        post: operations["resolveScheduleContact"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List every configured entity accessible to active staff */
        get: operations["listEntities"];
        put?: never;
        /** Create a dashboard entity (Director only) */
        post: operations["createEntity"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/xero/authorization": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Start a Director-owned Xero authorisation attempt */
        post: operations["startXeroAuthorization"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/work-items/{itemId}/vwork-job": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Create or link a vWork job */
        post: operations["createVworkJob"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/work-items/{itemId}/restore": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Restore an archived dashboard quote */
        post: operations["restoreQuote"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/work-items/{itemId}/operations/{operationId}/retry": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Retry a failed vWork job creation */
        post: operations["retryVworkOperation"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/work-items/{itemId}/operations/{operationId}/lookup": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Look up an unconfirmed vWork job */
        post: operations["lookupVworkOperation"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/work-items/{itemId}/mark-accepted": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Accept the quote in Xero and move the job to To schedule */
        post: operations["markQuoteAccepted"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/work-items/{itemId}/close-lost": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Close a quoted work item as lost */
        post: operations["closeWorkItemLost"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/work-items/{itemId}/archive": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Archive an expired quote in the dashboard */
        post: operations["archiveQuote"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/reopen-invoicing": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Return a job closed as needing no invoice to the invoicing queue */
        post: operations["reopenVworkJobInvoicing"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/refresh": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Read the job from vWork and its invoice from Xero again */
        post: operations["refreshVworkJob"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/quote-link": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Link an existing quote to a vWork job */
        post: operations["linkVworkJobQuote"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/notes/{noteId}/retry": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Retry a vWork note that was not delivered */
        post: operations["retryVworkJobNote"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/no-invoice-needed": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Record that a completed job needs no invoice */
        post: operations["closeVworkJobNoInvoice"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/job-sheet": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Create or recreate a linked invoice job sheet */
        post: operations["requestVworkJobSheet"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/job-sheet/retry": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Queue job sheet attachment delivery again */
        post: operations["retryVworkJobSheet"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/invoice": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Create a draft Xero invoice for a completed job, or link the one that exists */
        post: operations["createVworkJobInvoice"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/invoice-unlink": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Remove a job's invoice link, keeping the history */
        post: operations["unlinkVworkJobInvoice"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/invoice-review": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Review the draft invoice that would be created for a completed job */
        post: operations["reviewVworkJobInvoice"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/invoice-link": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Link an existing Xero sales invoice to a completed job */
        post: operations["linkVworkJobInvoice"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/mark-invoiced": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Mark selected completed jobs as invoiced, one result per job */
        post: operations["markVworkJobsInvoiced"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/sync": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read the entity's sync progress and last successful sync */
        get: operations["getWorkflowSync"];
        put?: never;
        /** Start syncing the entity's workflows, or join the running sync */
        post: operations["startWorkflowSync"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/green-line/sync": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read workflow sync status */
        get: operations["getGreenLineSync"];
        put?: never;
        /**
         * Refresh workflow quotes (use the entity sync)
         * @deprecated
         */
        post: operations["refreshGreenLine"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/sync": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read the last ten forecast sync runs */
        get: operations["getForecastSyncHistory"];
        put?: never;
        /**
         * Reconcile the entity forecast from its Xero organisation (use the entity sync)
         * @deprecated
         */
        post: operations["syncForecast"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/staffing": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["listForecastStaffing"];
        put?: never;
        post: operations["createForecastStaffing"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/staffing/{id}/deactivate": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["deactivateForecastStaffing"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/months/{month}/generate": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["generateForecastMonth"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/manual-items": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["listForecastManualItems"];
        put?: never;
        post: operations["createForecastManualItem"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/manual-items/{id}/deactivate": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["deactivateForecastManualItem"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/manual-items/grid": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["createForecastGridManualItem"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/grid-export": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["exportForecastGrid"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/documents/{id}/conflict": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post: operations["resolveForecastConflict"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/archive": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        /** Archive a dashboard entity (Director only). Records and the Xero grant are kept. */
        post: operations["archiveEntity"];
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/users/{userId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** View a dashboard staff account (Director only) */
        get: operations["getUser"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        /** Change a staff name, role or active status (Director only) */
        patch: operations["updateUser"];
        trace?: never;
    };
    "/api/v1/entities/{entityId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** View a configured entity by its stable dashboard ID */
        get: operations["getEntity"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        /** Rename a dashboard entity (Director only) */
        patch: operations["renameEntity"];
        trace?: never;
    };
    "/api/v1/entities/{entityId}/work-items/{itemId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read an entity's work item and timeline */
        get: operations["getWorkItem"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        /** Update the work item's follow-up date, notes and owner */
        patch: operations["updateWorkItem"];
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/assignment": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        /** Assign a job's outstanding action to an active Director or Financial Admin */
        patch: operations["assignVworkJob"];
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/staffing/{id}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch: operations["updateForecastStaffing"];
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/manual-items/{id}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get?: never;
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch: operations["updateForecastManualItem"];
        trace?: never;
    };
    "/api/v1/xero/callback": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Receive a single-use Xero OAuth callback and redirect without credentials */
        get: operations["xeroCallback"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/xero/attempts/{attemptId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read the current Director's result and authorised organisation choices */
        get: operations["getXeroAuthorizationAttempt"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/work-items": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List work items with entity-scoped filters and pagination */
        get: operations["listWorkItems"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/work-items/overview": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read the Director overview of work, cycle times and invoices */
        get: operations["getWorkItemOverview"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/work-items/my-work": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read the current user's work and attention queues */
        get: operations["getMyWork"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/vwork/groups": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read vWork groups and their entity mapping (Director only) */
        get: operations["listVworkGroups"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/staff": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List active assignment choices (Director or Financial Admin) */
        get: operations["listAssignableStaff"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List service requests from local data, 50 per page */
        get: operations["listServiceRequests"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/{id}/timeline": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Merged history of the request and its records */
        get: operations["getServiceRequestTimeline"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/{id}/deletion": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Whether a request can be deleted, and why not */
        get: operations["checkServiceRequestDeletion"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/workload": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Who holds which task (Director) */
        get: operations["getServiceRequestWorkload"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/record-link": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Find the request that holds a quote, job or appointment */
        get: operations["getServiceRequestRecordLink"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/needs-me": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Requests waiting on the current user */
        get: operations["getServiceRequestMyWork"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/duplicates": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Open requests with the same contact or site */
        get: operations["findServiceRequestDuplicates"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/choices": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Search records of one entity that are not on a request */
        get: operations["getServiceRequestChoices"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/service-requests/addresses": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Suggest up to 8 New Zealand addresses from the LINZ register */
        get: operations["searchAddresses"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read the local unified calendar; Auckland date boundaries, maximum 42 days */
        get: operations["getScheduleCalendar"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling/vwork-templates": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List the entity's vWork templates offered as the job type when a visit needs a quote */
        get: operations["listScheduleVworkTemplates"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling/preparation-tasks": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read the current user's outstanding quote preparation tasks for My Work */
        get: operations["getQuotePreparationTasks"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling/contacts": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Search up to 20 same-entity Xero contacts; explicit read-only lookup */
        get: operations["searchScheduleContacts"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling/choices": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Search local active jobs or same-entity quotes, 50 per page */
        get: operations["getScheduleChoices"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/scheduling/assigned": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read the open appointments and work periods assigned to the current user for My Work */
        get: operations["getAssignedScheduleEntries"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/permissions/modules": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["getEffectiveModules"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/me": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read the current active staff identity and server-side role */
        get: operations["getCurrentUser"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/forecast/combined": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["getCombinedForecast"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/xero": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read safe connection metadata for the selected entity */
        get: operations["getXeroConnection"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/work-items/{itemId}/vwork-templates": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List vWork templates for job creation */
        get: operations["listJobTemplates"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/work-items/{itemId}/job-draft": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Prepare a price-free vWork job draft */
        get: operations["getCreateJobDraft"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-workers/available": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List the vWork workers in the entity's groups for a Director to choose from */
        get: operations["availableVworkWorkers"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List the entity's vWork jobs with their invoicing status */
        get: operations["listVworkJobs"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read a vWork job with its history and notes */
        get: operations["getVworkJob"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-jobs/{jobId}/xero-contacts": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Search the entity's Xero contacts for a job's billing details */
        get: operations["searchVworkJobXeroContacts"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/vwork-catalogue": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** List available templates excluding those owned by another entity */
        get: operations["dispatchTemplates"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/invoices": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read a live filtered Xero invoice page; supplier bills require Director or Financial Admin */
        get: operations["listInvoices"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/invoices/{invoiceId}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read a live Xero invoice or supplier bill, including lines and payments */
        get: operations["getInvoice"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/invoices/{invoiceId}/attachments": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Read attachment metadata after verifying the entity and document type */
        get: operations["listInvoiceAttachments"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/invoices/{invoiceId}/attachments/{attachmentId}/file": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        /** Download a verified bounded file; safe PDF/raster content may be requested inline */
        get: operations["downloadInvoiceAttachment"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["getForecast"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/months/{month}/items": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["getForecastMonthItems"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/grid": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["getForecastGrid"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/documents": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["listForecastDocuments"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/documents/{id}": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["getForecastDocument"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/v1/entities/{entityId}/forecast/audit": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["getForecastAudit"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
    "/api/hello": {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        get: operations["hello"];
        put?: never;
        post?: never;
        delete?: never;
        options?: never;
        head?: never;
        patch?: never;
        trace?: never;
    };
}
export type webhooks = Record<string, never>;
export interface components {
    schemas: {
        SelectConnection: {
            /** Format: uuid */
            connectionId: string;
        };
        XeroConnection: {
            /** Format: uuid */
            entityId: string;
            /** @enum {string} */
            status: "CONNECTED" | "NOT_CONNECTED" | "NEEDS_RECONNECTION";
            organisationName?: string;
            maskedTenantId?: string;
            connectedBy?: string;
            /** Format: date-time */
            lastConfirmedAt?: string;
            /** Format: date-time */
            lastCheckedAt?: string;
            errorCode?: string;
            /** @enum {string} */
            quoteAccess?: "NOT_ENABLED" | "UNKNOWN" | "READY" | "RECONNECT_REQUIRED";
        };
        VworkConnectionRequest: {
            /** @description vWork API key; write only */
            apiKey: string;
        };
        /** @description All active staff see status; only Directors receive connection metadata. Credentials are never returned. */
        VworkConnection: {
            status: string;
            /** Format: uuid */
            configuredBy?: string;
            /** Format: date-time */
            configuredAt?: string;
            /** Format: date-time */
            verifiedAt?: string;
            errorCode?: string;
        };
        ServiceRequestContactFields: {
            name?: string;
            email?: string;
            phone?: string;
            mobile?: string;
        };
        ServiceRequestDraft: {
            /** Format: uuid */
            entityId: string;
            customerName?: string;
            contactDetails?: string;
            siteAddress?: string;
            issueDescription?: string;
            notes?: string;
            /** @enum {string} */
            source?: "PHONE" | "EMAIL" | "WALK_IN" | "OTHER";
            equipmentNote?: string;
            /** Format: date */
            preferredDate?: string;
            /** Format: uuid */
            ownerId?: string;
            /** Format: uuid */
            xeroContactId?: string;
            /** Format: int32 */
            version?: number;
            contactFields?: components["schemas"]["ServiceRequestContactFields"];
        };
        QuoteLineDraft: {
            description: string;
            quantity?: number;
            unitAmount?: number;
        };
        QuotePreparation: {
            /** Format: uuid */
            entryId?: string;
            /** Format: date-time */
            visitStartsAt?: string;
            lines?: components["schemas"]["QuoteLineDraft"][];
            /** Format: int32 */
            version?: number;
            /** Format: date-time */
            updatedAt?: string;
            quoted?: boolean;
            /** Format: uuid */
            quoteItemId?: string;
            quoteNumber?: string;
        };
        ServiceRequestAppointment: {
            /** Format: uuid */
            id?: string;
            kind?: string;
            status?: string;
            /** Format: date-time */
            startsAt?: string;
            /** Format: date-time */
            endsAt?: string;
            responsible?: components["schemas"]["ServiceRequestPerson"];
            employeeNames?: string[];
            outcome?: string;
            findings?: string;
            chargeable?: boolean;
            /** Format: uuid */
            quoteItemId?: string;
            /** Format: uuid */
            jobId?: string;
            syncStatus?: string;
            syncError?: string;
            jobType?: string;
            /** Format: uuid */
            bookingId?: string;
            bookingStatus?: string;
            invoice?: components["schemas"]["ServiceRequestVisitInvoice"];
        };
        ServiceRequestCapabilities: {
            edit?: boolean;
            link?: boolean;
            unlink?: boolean;
            close?: boolean;
            reopen?: boolean;
            createContact?: boolean;
            delete?: boolean;
        };
        ServiceRequestContact: {
            /** Format: uuid */
            id?: string;
            name?: string;
            xeroUrl?: string;
        };
        ServiceRequestDetail: {
            summary?: components["schemas"]["ServiceRequestSummary"];
            contactDetails?: string;
            notes?: string;
            /** @enum {string} */
            source?: "PHONE" | "EMAIL" | "WALK_IN" | "OTHER";
            equipmentNote?: string;
            /** Format: date */
            preferredDate?: string;
            contact?: components["schemas"]["ServiceRequestContact"];
            /** @enum {string} */
            closeReason?: "PAID" | "RESOLVED" | "NO_QUOTE_NEEDED" | "CUSTOMER_DECLINED" | "LOST" | "DUPLICATE" | "OTHER";
            closingNote?: string;
            /** Format: date-time */
            closedAt?: string;
            appointments?: components["schemas"]["ServiceRequestAppointment"][];
            quotes?: components["schemas"]["ServiceRequestQuote"][];
            jobs?: components["schemas"]["ServiceRequestJob"][];
            customerHistory?: components["schemas"]["ServiceRequestHistoryItem"][];
            capabilities?: components["schemas"]["ServiceRequestCapabilities"];
            contactFields?: components["schemas"]["ServiceRequestContactFields"];
            draftQuote?: components["schemas"]["ServiceRequestDraftQuote"];
            quotePreparations?: components["schemas"]["QuotePreparation"][];
        };
        ServiceRequestDraftQuote: {
            canCreate?: boolean;
            blockedReason?: string;
            /** @enum {string} */
            progress?: "NONE" | "IN_PROGRESS" | "FAILED" | "UNCONFIRMED";
            errorCode?: string;
            confirmationRequired?: boolean;
            /** Format: date */
            defaultExpiryDate?: string;
            salesTaxRate?: number;
            suggestedVworkTemplateRef?: string;
            jobReadiness?: string[];
        };
        ServiceRequestHistoryItem: {
            /** Format: uuid */
            id?: string;
            reference?: string;
            issueDescription?: string;
            /** @enum {string} */
            status?: "NEW" | "ASSESSMENT_SCHEDULED" | "AWAITING_QUOTE" | "QUOTE_OUT" | "QUOTE_DECISION" | "JOB_TO_CREATE" | "JOB_TO_SCHEDULE" | "JOB_SCHEDULED" | "READY_TO_INVOICE" | "INVOICE_DRAFT" | "INVOICED" | "CLOSURE_TO_CONFIRM" | "CLOSED" | "PAID";
            /** Format: date-time */
            createdAt?: string;
        };
        ServiceRequestJob: {
            /** Format: uuid */
            id?: string;
            vworkJobId?: string;
            reference?: string;
            vworkStatus?: string;
            invoicingStatus?: string;
            scheduled?: boolean;
            workerName?: string;
            invoiceNumber?: string;
            invoiceStatus?: string;
            invoiceUrl?: string;
            /** Format: uuid */
            invoiceId?: string;
        };
        ServiceRequestPerson: {
            /** Format: uuid */
            id?: string;
            name?: string;
            active?: boolean;
        };
        ServiceRequestQuote: {
            /** Format: uuid */
            id?: string;
            quoteNumber?: string;
            xeroStatus?: string;
            stage?: string;
            /** Format: date */
            expiryDate?: string;
            expired?: boolean;
            /** Format: date */
            followUpDate?: string;
            owner?: components["schemas"]["ServiceRequestPerson"];
            total?: string;
            currency?: string;
            xeroUrl?: string;
            removed?: boolean;
            archived?: boolean;
            vworkJobIssue?: string;
            description?: string;
        };
        ServiceRequestSummary: {
            /** Format: uuid */
            id?: string;
            /** Format: uuid */
            entityId?: string;
            entityName?: string;
            reference?: string;
            customerName?: string;
            siteAddress?: string;
            issueDescription?: string;
            /** @enum {string} */
            status?: "NEW" | "ASSESSMENT_SCHEDULED" | "AWAITING_QUOTE" | "QUOTE_OUT" | "QUOTE_DECISION" | "JOB_TO_CREATE" | "JOB_TO_SCHEDULE" | "JOB_SCHEDULED" | "READY_TO_INVOICE" | "INVOICE_DRAFT" | "INVOICED" | "CLOSURE_TO_CONFIRM" | "CLOSED" | "PAID";
            /** @enum {string} */
            nextAction?: "ARRANGE_ASSESSMENT" | "BOOK_VISIT" | "COMPLETE_VISIT" | "PREPARE_QUOTE" | "FOLLOW_UP_QUOTE" | "DECIDE_QUOTE" | "CREATE_JOB" | "SCHEDULE_JOB" | "COMPLETE_JOB" | "CREATE_INVOICE" | "REVIEW_INVOICE" | "SEND_INVOICE" | "AWAIT_PAYMENT" | "CONFIRM_CLOSE" | "NONE" | "CLOSE_REQUEST";
            owner?: components["schemas"]["ServiceRequestPerson"];
            actionOwner?: components["schemas"]["ServiceRequestPerson"];
            flags?: ("UNASSIGNED" | "QUOTE_DECISION_NEEDED" | "CHARGEABLE_VISIT" | "INVOICE_NEEDS_REVIEW" | "VWORK_JOB_CANCELLED" | "OVERDUE")[];
            /** Format: int32 */
            otherQuotes?: number;
            /** Format: int32 */
            otherJobs?: number;
            /** Format: date-time */
            statusEnteredAt?: string;
            /** Format: int32 */
            daysInStatus?: number;
            /** Format: date-time */
            createdAt?: string;
            /** Format: int32 */
            version?: number;
        };
        ServiceRequestVisitInvoice: {
            state?: string;
            errorCode?: string;
            /** Format: uuid */
            invoiceId?: string;
            invoiceNumber?: string;
            invoiceStatus?: string;
            invoiceUrl?: string;
        };
        QuotePreparationSave: {
            /** Format: int32 */
            version?: number;
            lines: components["schemas"]["QuoteLineDraft"][];
        };
        ServiceRequestSettingsUpdate: {
            /** Format: uuid */
            entityId: string;
            /** Format: int32 */
            overdueWorkingDays?: number;
            xeroShortCode?: string;
            /** Format: int32 */
            quoteExpiryDays?: number;
        };
        ServiceRequestSettings: {
            /** Format: uuid */
            entityId?: string;
            /** Format: int32 */
            overdueWorkingDays?: number;
            xeroShortCode?: string;
            canCreate?: boolean;
            canManage?: boolean;
            staff?: components["schemas"]["ServiceRequestPerson"][];
            /** Format: uuid */
            serviceManagerId?: string;
            /** Format: int32 */
            quoteExpiryDays?: number;
        };
        ScheduleDraft: {
            /** Format: uuid */
            entityId: string;
            kind: string;
            /** Format: uuid */
            jobId?: string;
            customerName?: string;
            contactDetails?: string;
            siteAddress?: string;
            description?: string;
            notes?: string;
            /** Format: date-time */
            startsAt: string;
            /** Format: date-time */
            endsAt: string;
            employeeIds: string[];
            /** Format: uuid */
            responsibleId?: string;
            /** Format: int32 */
            version?: number;
            acknowledgement?: string;
            /** Format: uuid */
            xeroContactId?: string;
            /** Format: uuid */
            serviceRequestId?: string;
            jobType?: string;
            /** Format: uuid */
            bookingId?: string;
        };
        ScheduleConflict: {
            /** Format: uuid */
            entryId?: string;
            /** Format: uuid */
            employeeId?: string;
            employeeName?: string;
            activity?: string;
            /** Format: date-time */
            startsAt?: string;
            /** Format: date-time */
            endsAt?: string;
            /** Format: int32 */
            version?: number;
        };
        ScheduleEntry: {
            /** Format: uuid */
            id?: string;
            /** Format: uuid */
            entityId?: string;
            entityName?: string;
            kind?: string;
            /** Format: uuid */
            jobId?: string;
            externalJobId?: string;
            customerName?: string;
            contactDetails?: string;
            siteAddress?: string;
            description?: string;
            notes?: string;
            /** Format: date-time */
            startsAt?: string;
            /** Format: date-time */
            endsAt?: string;
            employeeIds?: string[];
            /** Format: uuid */
            responsibleId?: string;
            status?: string;
            /** Format: uuid */
            quoteItemId?: string;
            syncStatus?: string;
            syncError?: string;
            /** Format: date-time */
            lastSyncedAt?: string;
            externalRef?: string;
            /** Format: int32 */
            version?: number;
            quoteNumber?: string;
            /** Format: uuid */
            xeroQuoteId?: string;
            jobStatus?: string;
            /** Format: uuid */
            xeroContactId?: string;
            xeroContactName?: string;
            /** Format: uuid */
            serviceRequestId?: string;
            serviceRequestReference?: string;
            outcome?: string;
            findings?: string;
            chargeable?: boolean;
            vworkTemplateRef?: string;
            jobReference?: string;
            jobType?: string;
            /** Format: uuid */
            bookingId?: string;
            bookingStatus?: string;
        };
        ScheduleSave: {
            saved?: boolean;
            entry?: components["schemas"]["ScheduleEntry"];
            conflicts?: components["schemas"]["ScheduleConflict"][];
            acknowledgement?: string;
        };
        Change: {
            /** Format: uuid */
            userId?: string;
            moduleId?: string;
            /** @enum {string} */
            previous?: "NO_ACCESS" | "READ_ONLY" | "READ_WRITE";
            /** @enum {string} */
            level?: "NO_ACCESS" | "READ_ONLY" | "READ_WRITE";
        };
        Update: {
            changes?: components["schemas"]["Change"][];
        };
        EffectiveModule: {
            id?: string;
            label?: string;
            group?: string;
            /** @enum {string} */
            level?: "NO_ACCESS" | "READ_ONLY" | "READ_WRITE";
        };
        Matrix: {
            modules?: components["schemas"]["Module"][];
            users?: components["schemas"]["User"][];
        };
        Module: {
            id?: string;
            label?: string;
            group?: string;
        };
        User: {
            /** Format: uuid */
            id?: string;
            displayName?: string;
            /** @enum {string} */
            role?: "DIRECTOR" | "FINANCIAL_ADMIN" | "STANDARD_USER" | "ADMIN";
            active?: boolean;
            modules?: components["schemas"]["EffectiveModule"][];
        };
        LineSave: {
            /** Format: uuid */
            lineItemId?: string;
            description: string;
            quantity?: number;
            unitAmount?: number;
        };
        QuoteDocumentSave: {
            /** Format: uuid */
            operationId: string;
            revision: string;
            /** Format: date */
            expiryDate: string;
            lines: components["schemas"]["LineSave"][];
        };
        Appointment: {
            /** Format: uuid */
            id?: string;
            kind?: string;
            status?: string;
            /** Format: date-time */
            startsAt?: string;
        };
        Line: {
            /** Format: uuid */
            lineItemId?: string;
            description?: string;
            quantity?: number;
            unitAmount?: number;
            lineAmount?: number;
        };
        LinkedInvoice: {
            /** Format: uuid */
            id?: string;
            number?: string;
            status?: string;
        };
        LinkedJob: {
            vworkJobId?: string;
            reference?: string;
            status?: string;
        };
        LinkedRequest: {
            /** Format: uuid */
            id?: string;
            reference?: string;
        };
        QuoteDocument: {
            /** Format: uuid */
            itemId?: string;
            number?: string;
            status?: string;
            customerName?: string;
            billingAddress?: string;
            streetAddress?: string;
            siteAddress?: string;
            addressesUnavailable?: boolean;
            /** Format: date */
            date?: string;
            /** Format: date */
            expiryDate?: string;
            assignedUser?: string;
            request?: components["schemas"]["LinkedRequest"];
            appointments?: components["schemas"]["Appointment"][];
            job?: components["schemas"]["LinkedJob"];
            invoice?: components["schemas"]["LinkedInvoice"];
            currency?: string;
            lineAmountTypes?: string;
            lines?: components["schemas"]["Line"][];
            subTotal?: number;
            totalTax?: number;
            total?: number;
            revision?: string;
            editable?: boolean;
            blockedReason?: string;
            visits?: components["schemas"]["QuotePreparation"][];
        };
        WorkerAssignment: {
            /** Format: uuid */
            employeeId?: string;
            workerId?: string;
        };
        Mapping: {
            /** Format: uuid */
            employeeId?: string;
            employeeName?: string;
            workerId?: string;
        };
        EntityVworkTemplateInput: {
            templateRef: string;
            isDefault: boolean;
        };
        EntityVworkTemplatesRequest: {
            templates: components["schemas"]["EntityVworkTemplateInput"][];
        };
        EntityVworkTemplate: {
            templateRef: string;
            isDefault: boolean;
        };
        VworkJobTypeTemplates: {
            breakdownTemplateRef?: string;
            maintenanceTemplateRef?: string;
        };
        EntityVworkGroupInput: {
            groupId: string;
            name?: string;
        };
        EntityVworkGroupsRequest: {
            groups: components["schemas"]["EntityVworkGroupInput"][];
        };
        EntityVworkGroup: {
            groupId: string;
            name?: string;
        };
        AssignInvoice: {
            /**
             * Format: uuid
             * @description Active staff ID; omit or use null to unassign
             */
            assigneeId?: string | null;
        };
        InvoiceOwner: {
            /** Format: uuid */
            id: string;
            displayName: string;
            active: boolean;
        };
        SalesAssignment: {
            /** Format: uuid */
            invoiceId: string;
            owner?: components["schemas"]["InvoiceOwner"];
        };
        SettingsRequest: {
            enabled: boolean;
            /** Format: uuid */
            defaultOwnerId?: string;
            /** Format: uuid */
            serviceManagerId?: string;
            /** Format: int32 */
            lateThresholdWorkingDays: number;
            /** Format: int32 */
            backfillDays: number;
            automaticSyncEnabled?: boolean;
            /** Format: int32 */
            automaticSyncIntervalMinutes?: number;
            /** Format: int32 */
            invoiceRecheckMinutes?: number;
            autoDraftInvoiceEnabled?: boolean;
            /** Format: int32 */
            quoteRetentionDays?: number;
        };
        /** @description All active staff see entity and enabled status; only Directors receive the other settings. */
        GreenLineSettings: {
            /** Format: uuid */
            entityId: string;
            enabled: boolean;
            /** Format: uuid */
            defaultOwnerId?: string;
            /** Format: uuid */
            serviceManagerId?: string;
            /** Format: int32 */
            lateThresholdWorkingDays?: number;
            /** Format: int32 */
            backfillDays?: number;
            automaticSyncEnabled?: boolean;
            /** Format: int32 */
            automaticSyncIntervalMinutes?: number;
            automaticSyncAvailable?: boolean;
            /** Format: int32 */
            invoiceRecheckMinutes?: number;
            autoDraftInvoiceEnabled?: boolean;
            /** Format: int32 */
            quoteRetentionDays?: number;
        };
        NoteRequest: {
            note?: string;
        };
        TransactionNote: {
            source?: string;
            /** Format: uuid */
            sourceId?: string;
            note?: string;
            /** Format: date-time */
            updatedAt?: string;
        };
        OpeningRequest: {
            /** Format: decimal */
            openingBalance?: string;
            source?: string;
        };
        OpeningBalance: {
            /** Format: decimal */
            openingBalance?: string;
            source?: string;
        };
        HighlightRequest: {
            month?: string;
            rowKey?: string;
            /** @enum {string} */
            colour?: "NONE" | "RED" | "YELLOW" | "GREEN";
        };
        AmountSaved: {
            saved?: boolean;
        };
        AmountRequest: {
            month?: string;
            direction?: string;
            scope?: string;
            key?: string;
            /** Format: decimal */
            amount?: string | null;
            reset?: boolean;
        };
        SplitLine: {
            /** Format: date */
            expectedDate?: string;
            /** Format: decimal */
            amount?: string;
        };
        SplitsRequest: {
            lines?: components["schemas"]["SplitLine"][];
        };
        AdjustmentState: {
            /** Format: uuid */
            documentId?: string;
            /** Format: date */
            expectedDateOverride?: string;
            excluded?: boolean;
            exclusionReason?: string;
            /** Format: date-time */
            dateConflictSince?: string;
            /** Format: date */
            previousXeroDate?: string;
            /** Format: date */
            newXeroDate?: string;
            lines?: components["schemas"]["Split"][];
        };
        Split: {
            /** Format: int32 */
            sequence?: number;
            /** Format: date */
            expectedDate?: string;
            /** Format: decimal */
            amount?: string;
        };
        AdjustmentChange: {
            /** Format: date */
            expectedDateOverride?: string;
            excluded?: boolean;
            exclusionReason?: string;
        };
        CompanyNoteRequest: {
            company: string;
            note: string;
        };
        CompanyNote: {
            company: string;
            note: string | null;
        };
        SetCalendarColour: {
            colour?: string | null;
        };
        Entity: {
            /** Format: uuid */
            id: string;
            displayName: string;
            calendarColour?: string | null;
        };
        CreateStaff: {
            /** Format: email */
            email: string;
            displayName: string;
            /** @enum {string} */
            role: "DIRECTOR" | "FINANCIAL_ADMIN" | "STANDARD_USER" | "ADMIN";
        };
        StaffMember: {
            /** Format: uuid */
            id: string;
            email: string;
            displayName: string;
            /** @enum {string} */
            role: "DIRECTOR" | "FINANCIAL_ADMIN" | "STANDARD_USER" | "ADMIN";
            active: boolean;
        };
        ServiceRequestContactCreate: {
            /** Format: int32 */
            version?: number;
            confirmNew?: boolean;
        };
        ServiceRequestContactMatch: {
            /** Format: uuid */
            id?: string;
            name?: string;
        };
        ServiceRequestContactResult: {
            /** @enum {string} */
            outcome?: "CREATED" | "LINKED_EXISTING" | "MATCHES_FOUND" | "UNAVAILABLE";
            matches?: components["schemas"]["ServiceRequestContactMatch"][];
            /** Format: uuid */
            contactId?: string;
        };
        ServiceRequestContactResolve: {
            billingAddress?: string;
        };
        ServiceRequestLinkAction: {
            /** Format: int32 */
            version?: number;
            /** @enum {string} */
            type: "APPOINTMENT" | "QUOTE" | "JOB";
            /** Format: uuid */
            recordId: string;
        };
        ServiceRequestReopen: {
            /** Format: int32 */
            version?: number;
        };
        ServiceRequestDraftQuoteCreate: {
            /** Format: uuid */
            operationId: string;
            /** Format: int32 */
            version?: number;
            /** Format: date */
            expiryDate: string;
            lines: components["schemas"]["ServiceRequestDraftQuoteLine"][];
            confirmNoQuoteInXero?: boolean;
            preparationEntryIds?: string[];
            vworkTemplateRef?: string;
        };
        ServiceRequestDraftQuoteLine: {
            description: string;
            quantity: number;
            unitAmount: number;
        };
        ServiceRequestClose: {
            /** Format: int32 */
            version?: number;
            /** @enum {string} */
            reason: "PAID" | "RESOLVED" | "NO_QUOTE_NEEDED" | "CUSTOMER_DECLINED" | "LOST" | "DUPLICATE" | "OTHER";
            note: string;
            confirmUnfinishedWork?: boolean;
        };
        ServiceRequestAssign: {
            /** Format: int32 */
            version?: number;
            /** Format: uuid */
            assigneeId: string;
        };
        ScheduleAction: {
            /** Format: int32 */
            version?: number;
            /** Format: uuid */
            quoteItemId?: string;
            outcome?: string;
            findings?: string;
            chargeable?: boolean;
            vworkTemplateRef?: string;
            quoteLines?: components["schemas"]["QuoteLineDraft"][];
        };
        Resolve: {
            /** Format: uuid */
            entityId: string;
            /** Format: uuid */
            contactId: string;
        };
        ScheduleContactDetails: {
            /** Format: uuid */
            id: string;
            /** Format: uuid */
            entityId: string;
            name: string;
            contactDetails: string;
            streetAddress: string;
            postalAddress: string;
            /** Format: date-time */
            fetchedAt: string;
            contactName: string;
            email: string;
            phone: string;
            mobile: string;
        };
        CreateEntity: {
            displayName: string;
        };
        XeroAuthorizationStart: {
            /** Format: uuid */
            attemptId: string;
            authorizationUrl: string;
            /** Format: date-time */
            expiresAt: string;
        };
        CreateJobRequest: {
            /** Format: int32 */
            version: number;
            reference: string;
            templateId: string;
            description: string;
            customer: string;
            contactPerson: string;
            phone: string;
            siteAddress: string;
            notes?: string;
            scope: components["schemas"]["CreateJobScopeLine"][];
            contactDetails?: components["schemas"]["VworkContactDetails"];
        };
        CreateJobScopeLine: {
            description: string;
            quantity: string;
        };
        VworkContactDetails: {
            firstName?: string;
            lastName?: string;
            email?: string;
            mobile?: string;
            fax?: string;
            billingAddress?: string;
            deliveryAddress?: string;
            additionalDetails?: string;
        };
        CreateJobResult: {
            /** Format: uuid */
            operationId: string;
            /** @enum {string} */
            outcome: "CREATED" | "LINKED_EXISTING" | "NOT_FOUND" | "ACCEPTED";
        };
        VersionRequest: {
            /** Format: int32 */
            version: number;
        };
        Detail: {
            summary?: components["schemas"]["Summary"];
            notes?: string;
            closingNote?: string;
            vwork?: components["schemas"]["VworkPanel"];
            links?: components["schemas"]["Links"];
            events?: components["schemas"]["EventView"][];
            operations?: components["schemas"]["OperationView"][];
            allowedActions?: ("EDIT_NOTES" | "CLOSE_LOST" | "CREATE_JOB" | "MARK_ACCEPTED")[];
            vworkJobIssue?: string;
        };
        EventDetails: {
            invoiceNumber?: string;
            closeReason?: string;
            reason?: string;
            /** Format: date */
            fromFollowUpDate?: string;
            /** Format: date */
            toFollowUpDate?: string;
            fromJob?: components["schemas"]["EventJob"];
            toJob?: components["schemas"]["EventJob"];
        };
        EventJob: {
            status?: string;
            technician?: string;
            /** Format: date-time */
            scheduledStart?: string;
            /** Format: date-time */
            completedAt?: string;
        };
        EventView: {
            /** Format: int64 */
            id?: number;
            /** Format: date-time */
            at?: string;
            actor?: components["schemas"]["StaffRef"];
            source?: string;
            eventType?: string;
            fromStage?: string;
            toStage?: string;
            /** Format: uuid */
            fromOwnerId?: string;
            /** Format: uuid */
            toOwnerId?: string;
            before?: string;
            after?: string;
            fromOwner?: components["schemas"]["StaffRef"];
            toOwner?: components["schemas"]["StaffRef"];
            details?: components["schemas"]["EventDetails"];
        };
        Links: {
            xeroQuoteUrl?: string;
            xeroInvoiceUrl?: string;
            vworkJobUrl?: string;
        };
        OperationView: {
            /** Format: uuid */
            id?: string;
            /** @enum {string} */
            kind?: "VWORK_CREATE_JOB" | "XERO_CREATE_INVOICE" | "XERO_ATTACH_REPORT" | "XERO_ACCEPT_QUOTE";
            /** @enum {string} */
            status?: "PENDING" | "UNKNOWN" | "FAILED" | "SUCCEEDED";
            /** @enum {string} */
            outcome?: "CREATED" | "LINKED_EXISTING" | "NOT_FOUND" | "ACCEPTED";
            /** Format: date-time */
            requestedAt?: string;
            allowLookup?: boolean;
            allowRetry?: boolean;
        };
        StaffRef: {
            /** Format: uuid */
            id?: string;
            displayName?: string;
        };
        Summary: {
            /** Format: uuid */
            id?: string;
            /** Format: uuid */
            entityId?: string;
            entityName?: string;
            /** Format: uuid */
            xeroQuoteId?: string;
            quoteNumber?: string;
            jobId?: string;
            vworkJobId?: string;
            customerName?: string;
            xeroQuoteStatus?: string;
            quoteTotal?: string;
            currency?: string;
            /** @enum {string} */
            stage?: "QUOTED" | "TO_SCHEDULE" | "JOB_CREATED" | "CLOSED";
            closeReason?: string;
            owner?: components["schemas"]["StaffRef"];
            /** Format: date */
            followUpDate?: string;
            /** Format: date-time */
            stageEnteredAt?: string;
            /** Format: int64 */
            daysInStage?: number;
            late?: boolean;
            nextAction?: string;
            flags?: string[];
            attention?: string[];
            /** Format: int32 */
            version?: number;
            /** Format: date */
            quoteExpiryDate?: string;
            archived?: boolean;
            /** Format: uuid */
            serviceRequestId?: string;
        };
        VworkPanel: {
            jobId?: string;
            jobNumber?: string;
            status?: string;
            technician?: string;
            /** Format: date-time */
            scheduledStart?: string;
            /** Format: date-time */
            completedAt?: string;
            technicianNotes?: string;
            reportStatus?: string;
            searchState?: string;
        };
        LookupResult: {
            /** @enum {string} */
            outcome?: "CREATED" | "LINKED_EXISTING" | "NOT_FOUND" | "ACCEPTED";
        };
        ReasonRequest: {
            /** Format: int32 */
            version: number;
            reason: string;
        };
        VworkJobVersionRequest: {
            /** Format: int32 */
            version: number;
        };
        VworkJob: {
            id: string;
            /** Format: uuid */
            entityId: string;
            entityName: string;
            reference?: string;
            customerName?: string;
            description?: string;
            vworkStatus: string;
            workerName?: string;
            /** Format: date-time */
            scheduledStart?: string;
            /** Format: date-time */
            completedAt?: string;
            deleted: boolean;
            quote?: components["schemas"]["VworkJobQuote"];
            invoice?: components["schemas"]["VworkJobInvoice"];
            invoicingStatus: string;
            nextAction?: string;
            reviewReason?: string;
            noInvoiceReason?: string;
            owner?: components["schemas"]["StaffRef"];
            historic: boolean;
            note?: components["schemas"]["VworkJobNote"];
            /** Format: date-time */
            syncedAt: string;
            /** Format: int32 */
            version: number;
            vworkUrl?: string;
        };
        VworkJobDetail: {
            job: components["schemas"]["VworkJob"];
            events: components["schemas"]["VworkJobEvent"][];
            notes: components["schemas"]["VworkJobNote"][];
            jobSheet?: components["schemas"]["VworkJobSheetStatus"];
        };
        VworkJobEvent: {
            /** Format: int64 */
            id: number;
            /** Format: date-time */
            at: string;
            actor?: components["schemas"]["StaffRef"];
            source: string;
            eventType: string;
            result?: string;
        };
        VworkJobInvoice: {
            /** Format: uuid */
            xeroInvoiceId: string;
            number?: string;
            status?: string;
            sentToContact?: boolean;
            total?: string;
            amountDue?: string;
            /** Format: date */
            invoiceDate?: string;
            /** Format: date */
            dueDate?: string;
            reference?: string;
            origin?: string;
            url?: string;
            /** Format: date-time */
            checkedAt?: string;
        };
        VworkJobNote: {
            /** Format: uuid */
            id: string;
            kind: string;
            status: string;
            /** Format: int32 */
            attempts: number;
            body: string;
            error?: string;
            /** Format: date-time */
            postedAt?: string;
            /** Format: date-time */
            nextAttemptAt?: string;
        };
        VworkJobQuote: {
            /** Format: uuid */
            workItemId: string;
            /** Format: uuid */
            xeroQuoteId: string;
            quoteNumber: string;
            xeroQuoteStatus: string;
            workflowStage: string;
            url?: string;
        };
        VworkJobSheetStatus: {
            /** @enum {string} */
            status: "PENDING" | "ATTACHED" | "FAILED" | "UNKNOWN";
            error?: string;
            retryScheduled: boolean;
        };
        VworkJobQuoteLinkRequest: {
            /** Format: int32 */
            version: number;
            /** Format: uuid */
            workItemId: string;
        };
        VworkJobReasonRequest: {
            /** Format: int32 */
            version: number;
            reason: string;
        };
        VworkJobSheetRequest: {
            /** Format: uuid */
            invoiceId: string;
            /** @enum {string} */
            action: "CREATE" | "RECREATE";
        };
        VworkJobBilling: {
            /** Format: uuid */
            contactId: string;
            currency: string;
            lineAmountTypes: string;
            lines: components["schemas"]["VworkJobBillingLine"][];
        };
        VworkJobBillingLine: {
            description: string;
            quantity: string;
            unitAmount: string;
            accountCode: string;
            taxType: string;
        };
        VworkJobCreateInvoiceRequest: {
            /** Format: int32 */
            version: number;
            fingerprint: string;
            billing?: components["schemas"]["VworkJobBilling"];
        };
        VworkJobInvoiceResult: {
            /** Format: uuid */
            operationId: string;
            outcome: string;
        };
        VworkJobReviewRequest: {
            billing?: components["schemas"]["VworkJobBilling"];
        };
        VworkJobInvoiceReview: {
            jobId: string;
            source: string;
            billingRequired: boolean;
            quoteNumber?: string;
            customer?: string;
            reference?: string;
            /** Format: int32 */
            lineCount?: number;
            total?: string;
            currency?: string;
            fingerprint?: string;
        };
        VworkJobLinkRequest: {
            /** Format: int32 */
            version: number;
            /** Format: uuid */
            invoiceId: string;
        };
        VworkJobMarkRequest: {
            jobIds: string[];
        };
        MarkInvoicedResult: {
            jobId: string;
            reference?: string;
            outcome: string;
            reason?: string;
        };
        MarkInvoicedSummary: {
            /** Format: int32 */
            selected: number;
            /** Format: int32 */
            updated: number;
            /** Format: int32 */
            alreadyInvoiced: number;
            /** Format: int32 */
            needsReview: number;
            /** Format: int32 */
            failed: number;
            results: components["schemas"]["MarkInvoicedResult"][];
        };
        WorkflowSyncStatus: {
            /** Format: uuid */
            entityId: string;
            /** @enum {string} */
            state: "IDLE" | "RUNNING" | "SUCCEEDED" | "PARTIAL" | "FAILED";
            canSync: boolean;
            /** Format: uuid */
            runId?: string;
            /** Format: date-time */
            startedAt?: string;
            /** Format: date-time */
            finishedAt?: string;
            /** Format: date-time */
            lastSuccessfulAt?: string;
            steps: components["schemas"]["WorkflowSyncStep"][];
        };
        WorkflowSyncStep: {
            /** @enum {string} */
            step: "QUOTES" | "VWORK_JOBS" | "INVOICE_STATUS" | "FORECAST";
            /** @enum {string} */
            state: "PENDING" | "SUCCEEDED" | "FAILED" | "SKIPPED";
            code?: string;
        };
        GreenLineSyncRun: {
            /** Format: uuid */
            id: string;
            status: string;
            /** Format: date-time */
            startedAt: string;
            /** Format: date-time */
            finishedAt?: string;
            errorCode?: string;
        };
        GreenLineSyncStatus: {
            /** Format: uuid */
            entityId: string;
            xero: components["schemas"]["GreenLineSystemSyncStatus"];
            vwork: components["schemas"]["GreenLineSystemSyncStatus"];
        };
        GreenLineSystemSyncStatus: {
            latest?: components["schemas"]["GreenLineSyncRun"];
            lastSuccess?: components["schemas"]["GreenLineSyncRun"];
            lastFailure?: components["schemas"]["GreenLineSyncRun"];
        };
        SyncRun: {
            /** Format: uuid */
            id?: string;
            trigger?: string;
            /** Format: date-time */
            startedAt?: string;
            /** Format: date-time */
            finishedAt?: string;
            status?: string;
            /** Format: int32 */
            documentsSeen?: number;
            /** Format: int32 */
            documentsInserted?: number;
            /** Format: int32 */
            documentsUpdated?: number;
            /** Format: int32 */
            documentsSettled?: number;
            /** Format: int32 */
            conflictsFlagged?: number;
            errorCode?: string;
            /** Format: int32 */
            upstreamStatus?: number;
            /** Format: int32 */
            dayLimitRemaining?: number;
            /** Format: int32 */
            minuteLimitRemaining?: number;
            /** Format: int32 */
            appMinuteLimitRemaining?: number;
        };
        StaffingRequest: {
            label?: string;
            /** Format: decimal */
            monthlyCost?: string;
            /** Format: int32 */
            payDayOfMonth?: number;
            startMonth?: string;
            endMonth?: string | null;
            active?: boolean;
            /** Format: decimal */
            hourlyRate?: string | null;
            /** Format: decimal */
            weeklyHours?: string | null;
            paymentFrequency?: string | null;
            /** Format: date */
            firstPayday?: string | null;
            /** Format: date */
            employmentStart?: string | null;
            /** Format: date */
            employmentEnd?: string | null;
        };
        StaffingLine: {
            /** Format: uuid */
            id?: string;
            label?: string;
            /** Format: decimal */
            monthlyCost?: string;
            /** Format: int32 */
            payDayOfMonth?: number;
            startMonth?: string;
            endMonth?: string;
            active?: boolean;
            /** Format: decimal */
            hourlyRate?: string | null;
            /** Format: decimal */
            weeklyHours?: string | null;
            paymentFrequency?: string | null;
            /** Format: date */
            firstPayday?: string | null;
            /** Format: date */
            employmentStart?: string | null;
            /** Format: date */
            employmentEnd?: string | null;
        };
        GenerationResult: {
            month?: string;
            state?: string;
            generatable?: boolean;
            /** Format: int32 */
            generationCount?: number;
            /** Format: int32 */
            addedLines?: number;
            addedReceipts?: number;
            addedPayments?: number;
        };
        ManualRequest: {
            direction?: string;
            category?: string;
            description?: string;
            /** Format: decimal */
            amount?: string;
            recurrence?: string;
            /** Format: int32 */
            dayOfMonth?: number;
            startMonth?: string;
            endMonth?: string | null;
            active?: boolean;
        };
        ManualItem: {
            /** Format: uuid */
            id?: string;
            direction?: string;
            category?: string;
            description?: string;
            /** Format: decimal */
            amount?: string;
            recurrence?: string;
            /** Format: int32 */
            dayOfMonth?: number;
            startMonth?: string;
            endMonth?: string;
            active?: boolean;
        };
        GridManualRequest: {
            item?: components["schemas"]["ManualRequest"];
            positionBefore?: string | null;
        };
        ConflictRequest: {
            resolution?: string;
        };
        UpdateStaff: {
            displayName: string;
            /** @enum {string} */
            role: "DIRECTOR" | "FINANCIAL_ADMIN" | "STANDARD_USER" | "ADMIN";
            active: boolean;
        };
        RenameEntity: {
            displayName: string;
        };
        UpdateRequest: {
            /** Format: int32 */
            version: number;
            /** Format: date */
            followUpDate?: string;
            notes?: string;
            clearFollowUp?: boolean;
            /** Format: uuid */
            ownerId?: string;
            clearOwner?: boolean;
        };
        VworkJobAssignRequest: {
            /** Format: int32 */
            version: number;
            /** Format: uuid */
            ownerId?: string;
        };
        XeroAuthorizationAttempt: {
            /** Format: uuid */
            id: string;
            /** Format: uuid */
            entityId: string;
            /** @enum {string} */
            state: "AWAITING_CALLBACK" | "PROCESSING" | "READY" | "FAILED" | "COMPLETED";
            errorCode?: string;
            /** Format: int32 */
            upstreamStatus?: number;
            choices: components["schemas"]["XeroTenantChoice"][];
            expectedOrganisation?: string;
        };
        XeroTenantChoice: {
            /** Format: uuid */
            connectionId: string;
            name: string;
            linked: boolean;
        };
        WorkItemPage: {
            items?: components["schemas"]["Summary"][];
            /** Format: int32 */
            page?: number;
            /** Format: int32 */
            pageSize?: number;
            /** Format: int64 */
            total?: number;
            /** Format: int64 */
            totalPages?: number;
        };
        Overview: {
            /** Format: date-time */
            generatedAt?: string;
            /** Format: date */
            from?: string;
            /** Format: date */
            to?: string;
            stages?: components["schemas"]["OverviewStageTotal"][];
            closed?: components["schemas"]["OverviewClosedTotal"][];
            openItems?: components["schemas"]["OverviewItem"][];
            openTruncated?: boolean;
            uninvoiced?: components["schemas"]["OverviewJob"][];
            uninvoicedTruncated?: boolean;
            unsent?: components["schemas"]["OverviewJob"][];
            unsentTruncated?: boolean;
            cycleTimes?: components["schemas"]["OverviewCycleTime"][];
            /** Format: int32 */
            completedTotal?: number;
            completedByTechnician?: components["schemas"]["OverviewPersonCount"][];
        };
        OverviewClosedTotal: {
            reason?: string;
            /** Format: int32 */
            count?: number;
        };
        OverviewCycleTime: {
            /** @enum {string} */
            step?: "QUOTE_TO_ACCEPTED" | "ACCEPTED_TO_JOB_CREATED" | "QUOTE_TO_JOB_CREATED";
            /** Format: double */
            medianDays?: number;
            /** Format: double */
            averageDays?: number;
            /** Format: int32 */
            sampleSize?: number;
            /** Format: int32 */
            excludedBackfilled?: number;
            /** Format: int32 */
            excludedNoStart?: number;
            /** Format: int32 */
            excludedOutOfOrder?: number;
        };
        OverviewItem: {
            summary?: components["schemas"]["Summary"];
        };
        OverviewJob: {
            /** Format: uuid */
            entityId?: string;
            entityName?: string;
            vworkJobId?: string;
            reference?: string;
            customerName?: string;
            /** Format: date-time */
            completedAt?: string;
            invoicingStatus?: string;
            historic?: boolean;
            owner?: components["schemas"]["StaffRef"];
            invoiceNumber?: string;
            /** Format: uuid */
            invoiceId?: string;
        };
        OverviewMoney: {
            currency?: string;
            amount?: string;
        };
        OverviewPersonCount: {
            /** Format: uuid */
            id?: string;
            name?: string;
            /** Format: int32 */
            count?: number;
        };
        OverviewStageTotal: {
            /** @enum {string} */
            stage?: "QUOTED" | "TO_SCHEDULE" | "JOB_CREATED" | "CLOSED";
            /** Format: int32 */
            count?: number;
            totals?: components["schemas"]["OverviewMoney"][];
        };
        MyWork: {
            needsAction?: components["schemas"]["Summary"][];
            waiting?: components["schemas"]["Summary"][];
            needsAttention?: components["schemas"]["Summary"][];
            vworkJobs?: components["schemas"]["VworkJob"][];
            /** Format: date-time */
            generatedAt?: string;
            truncated?: boolean;
        };
        VworkGroup: {
            groupId: string;
            name: string;
            /** Format: uuid */
            entityId?: string;
        };
        StaffOption: {
            /** Format: uuid */
            id: string;
            displayName: string;
        };
        ServiceRequestCounts: {
            /** Format: int32 */
            open?: number;
            /** Format: int32 */
            needsMe?: number;
            /** Format: int32 */
            unassigned?: number;
            /** Format: int32 */
            overdue?: number;
        };
        ServiceRequestPage: {
            items?: components["schemas"]["ServiceRequestSummary"][];
            /** Format: int32 */
            page?: number;
            more?: boolean;
            counts?: components["schemas"]["ServiceRequestCounts"];
        };
        ServiceRequestTimeline: {
            items?: components["schemas"]["ServiceRequestTimelineEntry"][];
            truncated?: boolean;
        };
        ServiceRequestTimelineEntry: {
            /** Format: date-time */
            at?: string;
            recordType?: string;
            eventType?: string;
            actorName?: string;
            recordLabel?: string;
        };
        ServiceRequestDeletion: {
            reference?: string;
            /** Format: int32 */
            version?: number;
            deletable?: boolean;
            blockers?: string[];
        };
        ServiceRequestPersonWorkload: {
            person?: components["schemas"]["ServiceRequestPerson"];
            /** Format: int32 */
            requests?: number;
            /** Format: int32 */
            quotes?: number;
            /** Format: int32 */
            jobs?: number;
            /** Format: int32 */
            invoices?: number;
            /** Format: int32 */
            overdue?: number;
            tasks?: components["schemas"]["ServiceRequestTask"][];
        };
        ServiceRequestStatusCount: {
            /** @enum {string} */
            status?: "NEW" | "ASSESSMENT_SCHEDULED" | "AWAITING_QUOTE" | "QUOTE_OUT" | "QUOTE_DECISION" | "JOB_TO_CREATE" | "JOB_TO_SCHEDULE" | "JOB_SCHEDULED" | "READY_TO_INVOICE" | "INVOICE_DRAFT" | "INVOICED" | "CLOSURE_TO_CONFIRM" | "CLOSED" | "PAID";
            /** Format: int32 */
            count?: number;
        };
        ServiceRequestTask: {
            /** @enum {string} */
            kind?: "REQUEST" | "QUOTE_FOLLOW_UP" | "JOB" | "INVOICE";
            /** Format: uuid */
            id?: string;
            /** Format: uuid */
            entityId?: string;
            entityName?: string;
            label?: string;
            customerName?: string;
            action?: string;
            /** Format: int32 */
            ageDays?: number;
            overdue?: boolean;
            /** Format: uuid */
            requestId?: string;
            requestReference?: string;
            externalId?: string;
        };
        ServiceRequestWorkload: {
            /** Format: date-time */
            generatedAt?: string;
            byStatus?: components["schemas"]["ServiceRequestStatusCount"][];
            /** Format: int32 */
            open?: number;
            /** Format: int32 */
            unassigned?: number;
            /** Format: int32 */
            overdue?: number;
            people?: components["schemas"]["ServiceRequestPersonWorkload"][];
            truncated?: boolean;
        };
        ServiceRequestRecordLink: {
            /** Format: uuid */
            recordId?: string;
            externalId?: string;
            /** @enum {string} */
            type?: "APPOINTMENT" | "QUOTE" | "JOB";
            /** Format: uuid */
            requestId?: string;
            reference?: string;
            customerName?: string;
            canLink?: boolean;
        };
        ServiceRequestMyWork: {
            items?: components["schemas"]["ServiceRequestSummary"][];
            links?: components["schemas"]["ServiceRequestRecordLink"][];
            truncated?: boolean;
        };
        ServiceRequestDuplicate: {
            /** Format: uuid */
            id?: string;
            reference?: string;
            customerName?: string;
            siteAddress?: string;
            /** @enum {string} */
            status?: "NEW" | "ASSESSMENT_SCHEDULED" | "AWAITING_QUOTE" | "QUOTE_OUT" | "QUOTE_DECISION" | "JOB_TO_CREATE" | "JOB_TO_SCHEDULE" | "JOB_SCHEDULED" | "READY_TO_INVOICE" | "INVOICE_DRAFT" | "INVOICED" | "CLOSURE_TO_CONFIRM" | "CLOSED" | "PAID";
        };
        ServiceRequestChoice: {
            /** Format: uuid */
            id?: string;
            label?: string;
            customerName?: string;
            detail?: string;
        };
        ServiceRequestChoices: {
            items?: components["schemas"]["ServiceRequestChoice"][];
            more?: boolean;
        };
        ScheduleCalendar: {
            entries?: components["schemas"]["ScheduleEntry"][];
            employees?: components["schemas"]["ScheduleEmployee"][];
            truncated?: boolean;
            serviceManagerEntityIds?: string[];
        };
        ScheduleEmployee: {
            /** Format: uuid */
            id?: string;
            name?: string;
            active?: boolean;
        };
        ScheduleVworkTemplate: {
            id?: string;
            name?: string;
            isDefault?: boolean;
        };
        PreparationTask: {
            /** Format: uuid */
            entryId?: string;
            /** Format: uuid */
            entityId?: string;
            entityName?: string;
            customerName?: string;
            description?: string;
            /** Format: date-time */
            startsAt?: string;
            draftQuoteStatus?: string;
            draftQuoteError?: string;
            requestReference?: string;
            draftQuoteNumber?: string;
            /** Format: uuid */
            serviceRequestId?: string;
        };
        ScheduleContactOption: {
            /** Format: uuid */
            id: string;
            name: string;
        };
        ScheduleChoice: {
            /** Format: uuid */
            id?: string;
            /** Format: uuid */
            entityId?: string;
            label?: string;
            customerName?: string;
            description?: string;
            schedulingStatus?: string;
            siteAddress?: string;
            contactDetails?: string;
        };
        ScheduleChoices: {
            items?: components["schemas"]["ScheduleChoice"][];
            /** Format: int32 */
            page?: number;
            more?: boolean;
        };
        MeResponse: {
            subject: string;
            /** @enum {string} */
            role: "DIRECTOR" | "FINANCIAL_ADMIN" | "STANDARD_USER" | "ADMIN";
            displayName: string;
        };
        CombinedView: {
            financialYearStart?: string;
            financialYearLabel?: string;
            months?: components["schemas"]["MonthRow"][];
            entities?: components["schemas"]["EntitySummary"][];
            complete?: boolean;
        };
        EntitySummary: {
            /** Format: uuid */
            entityId?: string;
            entityName?: string;
            months?: components["schemas"]["MonthRow"][];
            exceptions?: string[];
            complete?: boolean;
        };
        MonthRow: {
            month: string;
            /** Format: decimal */
            opening?: string | null;
            /** Format: decimal */
            receipts?: string | null;
            /** Format: decimal */
            payments?: string | null;
            /** Format: decimal */
            net?: string | null;
            /** Format: decimal */
            closing?: string | null;
            /** Format: int32 */
            receiptCount: number;
            /** Format: int32 */
            paymentCount: number;
            containsOverdue: boolean;
            /** @enum {string} */
            state: "GENERATED" | "PREVIEW" | "NOT_GENERATED";
            generatable: boolean;
            /** Format: date-time */
            generatedAt?: string;
            /** Format: int32 */
            pendingNewItems: number;
            /** @enum {string|null} */
            openingSource?: "MANUAL" | "OVERRIDE" | "CARRIED_FORWARD" | null;
        };
        VworkAvailableTemplate: {
            id: string;
            name: string;
        };
        VworkJobTemplates: {
            templates: components["schemas"]["VworkAvailableTemplate"][];
            preferredTemplate?: string;
        };
        CreateJobDraft: {
            /** Format: uuid */
            entityId: string;
            /** Format: uuid */
            itemId: string;
            /** Format: int32 */
            version: number;
            reference?: string;
            quoteNumber: string;
            customer?: string;
            contactPerson?: string;
            phone?: string;
            siteAddress?: string;
            scope: components["schemas"]["ScopeLine"][];
            templates: components["schemas"]["Template"][];
            defaultTemplate?: string;
            missingFields: string[];
            contactDetails?: components["schemas"]["VworkContactDetails"];
        };
        ScopeLine: {
            description?: string;
            quantity?: string;
        };
        Template: {
            templateRef?: string;
            isDefault?: boolean;
        };
        VworkAvailableWorker: {
            id: string;
            name: string;
        };
        VworkJobPage: {
            items: components["schemas"]["VworkJob"][];
            /** Format: int32 */
            page: number;
            /** Format: int32 */
            pageSize: number;
            /** Format: int32 */
            pageCount: number;
            /** Format: int32 */
            itemCount: number;
            /** Format: date-time */
            generatedAt: string;
        };
        XeroContactOption: {
            /** Format: uuid */
            id: string;
            name: string;
        };
        InvoiceLinkedJob: {
            vworkJobId: string;
            reference?: string;
            quoteNumber?: string;
            invoicingStatus?: string;
            /** Format: uuid */
            quoteItemId?: string;
            /** Format: uuid */
            serviceRequestId?: string;
            serviceRequestReference?: string;
        };
        InvoicePage: {
            items: components["schemas"]["InvoiceSummary"][];
            /** Format: int32 */
            page: number;
            /** Format: int32 */
            pageSize: number;
            /** Format: int32 */
            pageCount: number;
            /** Format: int64 */
            itemCount: number;
        };
        InvoiceSummary: {
            /** Format: uuid */
            id: string;
            /** @enum {string} */
            type: "ACCREC" | "ACCPAY";
            number?: string;
            reference?: string;
            contact: string;
            /** Format: date */
            date: string;
            /** Format: date */
            dueDate?: string;
            /** Format: decimal */
            total?: string;
            /** Format: decimal */
            amountDue?: string;
            currency?: string;
            /** @enum {string} */
            status: "DRAFT" | "SUBMITTED" | "AUTHORISED" | "PAID" | "VOIDED" | "DELETED";
            overdue: boolean;
            owner?: components["schemas"]["InvoiceOwner"];
            linkedJob?: components["schemas"]["InvoiceLinkedJob"];
        };
        InvoiceDetail: {
            invoice: components["schemas"]["InvoiceSummary"];
            /** Format: decimal */
            subtotal?: string;
            /** Format: decimal */
            tax?: string;
            /** Format: decimal */
            amountPaid?: string;
            /** Format: decimal */
            amountCredited?: string;
            lines: components["schemas"]["InvoiceLine"][];
            payments: components["schemas"]["InvoicePayment"][];
            /** @enum {string} */
            taxBasis?: "EXCLUSIVE" | "INCLUSIVE" | "NO_TAX";
            xeroUrl?: string;
        };
        InvoiceLine: {
            description?: string;
            /** Format: decimal */
            quantity?: string;
            /** Format: decimal */
            unitAmount?: string;
            /** Format: decimal */
            lineAmount?: string;
            /** Format: decimal */
            taxAmount?: string;
        };
        InvoicePayment: {
            /** Format: uuid */
            id?: string;
            /** Format: date */
            date?: string;
            /** Format: decimal */
            amount?: string;
            reference?: string;
        };
        InvoiceAttachment: {
            /** Format: uuid */
            id: string;
            fileName: string;
            contentType: string;
            /** Format: int64 */
            size: number;
            previewable: boolean;
        };
        BeyondWindow: {
            /** Format: decimal */
            receipts?: string;
            /** Format: decimal */
            payments?: string;
        };
        Exclusion: {
            /** Format: uuid */
            documentId?: string;
            number?: string;
            reason?: string;
        };
        ForecastException: {
            kind?: string;
            /** Format: uuid */
            documentId?: string;
            message?: string;
        };
        ForecastView: {
            /** Format: uuid */
            entityId: string;
            entityName: string;
            financialYearStart: string;
            financialYearLabel: string;
            months: components["schemas"]["MonthRow"][];
            totals: components["schemas"]["Totals"];
            exceptions: components["schemas"]["ForecastException"][];
            beyondWindow: components["schemas"]["BeyondWindow"];
            exclusions: components["schemas"]["Exclusion"][];
            /** Format: date-time */
            lastSuccessfulSyncAt?: string;
            lastRun?: components["schemas"]["LastRun"];
            syncStale: boolean;
            openingBalanceSource?: string;
        };
        LastRun: {
            status?: string;
            /** Format: date-time */
            finishedAt?: string;
            errorCode?: string;
        };
        Totals: {
            /** Format: decimal */
            receipts?: string | null;
            /** Format: decimal */
            payments?: string | null;
            /** Format: decimal */
            closing?: string | null;
        };
        Contribution: {
            /** Format: uuid */
            sourceId?: string;
            source?: string;
            direction?: string;
            category?: string;
            number?: string;
            label?: string;
            /** Format: date */
            date?: string;
            bucket?: string;
            /** Format: decimal */
            amount?: string;
            /** @enum {string} */
            rule?: "SPLIT" | "OVERRIDE" | "XERO_EXPECTED_DATE" | "DUE_DATE" | "ISSUE_DATE" | "MANUAL" | "STAFFING";
            overdue?: boolean;
            /** Format: int32 */
            splitSequence?: number;
            /** Format: int32 */
            splitCount?: number;
            /** Format: date */
            issueDate?: string;
            /** Format: date */
            dueDate?: string;
        };
        MonthItems: {
            month: string;
            state: string;
            generatable: boolean;
            items: components["schemas"]["Contribution"][];
            notes: components["schemas"]["TransactionNote"][];
        };
        Grid: {
            /** Format: uuid */
            entityId: string;
            months: components["schemas"]["Month"][];
            rows: components["schemas"]["Row"][];
            companyNotes: {
                [key: string]: string;
            };
            highlights: {
                [key: string]: {
                    [key: string]: string;
                };
            };
        };
        Month: {
            month: string;
            available: boolean;
            /** Format: date-time */
            generatedAt: string | null;
            moneyIn: string | null;
            moneyOut: string | null;
            staffingExpenses: string | null;
            opening: string | null;
            closing: string | null;
            openingSource: string | null;
            openingNote: string | null;
        };
        Row: {
            /** @enum {string} */
            direction: "IN" | "OUT";
            contact: string;
            company: string;
            amounts: {
                [key: string]: string;
            };
            companyAmounts: {
                [key: string]: string;
            };
            /** Format: uuid */
            documentId: string;
            note: string | null;
            source: string;
            positionBefore: string | null;
            paidAmounts: {
                [key: string]: string;
            };
            overdue: boolean;
            settled: boolean;
        };
        DocumentPage: {
            items?: components["schemas"]["StoredDocument"][];
            /** Format: int32 */
            page?: number;
            /** Format: int32 */
            pageSize?: number;
            /** Format: int64 */
            itemCount?: number;
        };
        StoredDocument: {
            /** Format: uuid */
            id?: string;
            type?: string;
            number?: string;
            contact?: string;
            status?: string;
            outstanding?: boolean;
            /** Format: date */
            dueDate?: string;
            /** Format: date */
            xeroExpectedDate?: string;
            /** Format: decimal */
            amountDue?: string;
            adjustment?: components["schemas"]["AdjustmentState"];
        };
        AuditPage: {
            items?: components["schemas"]["AuditRow"][];
            /** Format: int32 */
            page?: number;
            /** Format: int32 */
            pageSize?: number;
            /** Format: int64 */
            itemCount?: number;
        };
        AuditRow: {
            /** Format: int64 */
            id?: number;
            /** Format: uuid */
            actorId?: string;
            /** Format: date-time */
            at?: string;
            recordTable?: string;
            recordKey?: string;
            action?: string;
            before?: {
                [key: string]: unknown;
            };
            after?: {
                [key: string]: unknown;
            };
        };
        HelloResponse: {
            message?: string;
        };
    };
    responses: never;
    parameters: never;
    requestBodies: never;
    headers: never;
    pathItems: never;
}
export type $defs = Record<string, never>;
export interface operations {
    confirmXeroConnection: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                attemptId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SelectConnection"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["XeroConnection"];
                };
            };
        };
    };
    getVworkConnection: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkConnection"];
                };
            };
        };
    };
    connectVwork: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VworkConnectionRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkConnection"];
                };
            };
        };
    };
    disconnectVwork: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkConnection"];
                };
            };
        };
    };
    getServiceRequest: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestDetail"];
                };
            };
        };
    };
    saveServiceRequest: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ServiceRequestDraft"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestDetail"];
                };
            };
        };
    };
    deleteServiceRequest: {
        parameters: {
            query: {
                version: number;
            };
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description No Content */
            204: {
                headers: {
                    [name: string]: unknown;
                };
                content?: never;
            };
        };
    };
    saveServiceRequestQuotePreparation: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
                entryId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["QuotePreparationSave"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["QuotePreparation"];
                };
            };
        };
    };
    getServiceRequestSettings: {
        parameters: {
            query: {
                entityId: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestSettings"];
                };
            };
        };
    };
    updateServiceRequestSettings: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ServiceRequestSettingsUpdate"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestSettings"];
                };
            };
        };
    };
    getScheduleEntry: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ScheduleEntry"];
                };
            };
        };
    };
    saveScheduleEntry: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ScheduleDraft"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ScheduleSave"];
                };
            };
        };
    };
    getVisitQuotePreparation: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["QuotePreparation"];
                };
            };
        };
    };
    saveVisitQuotePreparation: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["QuotePreparationSave"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["QuotePreparation"];
                };
            };
        };
    };
    getPermissionMatrix: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["Matrix"];
                };
            };
        };
    };
    updatePermissionMatrix: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["Update"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["Matrix"];
                };
            };
        };
    };
    getQuoteDocument: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["QuoteDocument"];
                };
            };
        };
    };
    saveQuoteDocument: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["QuoteDocumentSave"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["QuoteDocument"];
                };
            };
        };
    };
    dispatchWorkers: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Mapping"][];
                };
            };
        };
    };
    saveDispatchWorker: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["WorkerAssignment"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Mapping"][];
                };
            };
        };
    };
    listEntityVworkTemplates: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EntityVworkTemplate"][];
                };
            };
        };
    };
    updateEntityVworkTemplates: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["EntityVworkTemplatesRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EntityVworkTemplate"][];
                };
            };
        };
    };
    getVworkJobTypeTemplates: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobTypeTemplates"];
                };
            };
        };
    };
    updateVworkJobTypeTemplates: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VworkJobTypeTemplates"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobTypeTemplates"];
                };
            };
        };
    };
    listEntityVworkGroups: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EntityVworkGroup"][];
                };
            };
        };
    };
    updateEntityVworkGroups: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["EntityVworkGroupsRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["EntityVworkGroup"][];
                };
            };
        };
    };
    assignSalesInvoice: {
        parameters: {
            query?: {
                type?: "ACCREC" | "ACCPAY";
            };
            header?: never;
            path: {
                entityId: string;
                invoiceId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["AssignInvoice"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["SalesAssignment"];
                };
            };
        };
    };
    getGreenLineSettings: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["GreenLineSettings"];
                };
            };
        };
    };
    updateGreenLineSettings: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SettingsRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["GreenLineSettings"];
                };
            };
        };
    };
    saveForecastTransactionNote: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                source: string;
                sourceId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["NoteRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["TransactionNote"];
                };
            };
        };
    };
    getForecastOpeningBalance: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                month: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["OpeningBalance"];
                };
            };
        };
    };
    saveForecastOpeningBalance: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                month: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["OpeningRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["OpeningBalance"];
                };
            };
        };
    };
    saveForecastGridHighlight: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["HighlightRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["AmountSaved"];
                };
            };
        };
    };
    saveForecastGridAmount: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["AmountRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["AmountSaved"];
                };
            };
        };
    };
    splitForecastDocument: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SplitsRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["AdjustmentState"];
                };
            };
        };
    };
    adjustForecastDocument: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["AdjustmentChange"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["AdjustmentState"];
                };
            };
        };
    };
    saveForecastCompanyNote: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["CompanyNoteRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["CompanyNote"];
                };
            };
        };
    };
    setEntityCalendarColour: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["SetCalendarColour"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Entity"];
                };
            };
        };
    };
    listUsers: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StaffMember"][];
                };
            };
        };
    };
    createUser: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["CreateStaff"];
            };
        };
        responses: {
            /** @description Created */
            201: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StaffMember"];
                };
            };
        };
    };
    createServiceRequestXeroContact: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ServiceRequestContactCreate"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestContactResult"];
                };
            };
        };
    };
    resolveServiceRequestXeroContact: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody?: {
            content: {
                "application/json": components["schemas"]["ServiceRequestContactResolve"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestContactResult"];
                };
            };
        };
    };
    unlinkServiceRequestRecord: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ServiceRequestLinkAction"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestDetail"];
                };
            };
        };
    };
    reopenServiceRequest: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ServiceRequestReopen"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestDetail"];
                };
            };
        };
    };
    linkServiceRequestRecord: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ServiceRequestLinkAction"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestDetail"];
                };
            };
        };
    };
    createServiceRequestDraftQuote: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ServiceRequestDraftQuoteCreate"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestDetail"];
                };
            };
        };
    };
    closeServiceRequest: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ServiceRequestClose"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestDetail"];
                };
            };
        };
    };
    assignServiceRequest: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ServiceRequestAssign"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestDetail"];
                };
            };
        };
    };
    createScheduledVworkJob: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ScheduleEntry"];
                };
            };
        };
    };
    linkAppointmentQuote: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ScheduleAction"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ScheduleEntry"];
                };
            };
        };
    };
    completeQuotingAppointment: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ScheduleAction"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ScheduleEntry"];
                };
            };
        };
    };
    cancelScheduleEntry: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ScheduleAction"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ScheduleEntry"];
                };
            };
        };
    };
    resolveScheduleContact: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["Resolve"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ScheduleContactDetails"];
                };
            };
        };
    };
    listEntities: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Entity"][];
                };
            };
        };
    };
    createEntity: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["CreateEntity"];
            };
        };
        responses: {
            /** @description Created */
            201: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Entity"];
                };
            };
        };
    };
    startXeroAuthorization: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["XeroAuthorizationStart"];
                };
            };
        };
    };
    createVworkJob: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["CreateJobRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CreateJobResult"];
                };
            };
        };
    };
    restoreQuote: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VersionRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["Detail"];
                };
            };
        };
    };
    retryVworkOperation: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
                operationId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["CreateJobRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CreateJobResult"];
                };
            };
        };
    };
    lookupVworkOperation: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
                operationId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["LookupResult"];
                };
            };
        };
    };
    markQuoteAccepted: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VersionRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Detail"];
                };
            };
        };
    };
    closeWorkItemLost: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ReasonRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Detail"];
                };
            };
        };
    };
    archiveQuote: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VersionRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["Detail"];
                };
            };
        };
    };
    reopenVworkJobInvoicing: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VworkJobVersionRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobDetail"];
                };
            };
        };
    };
    refreshVworkJob: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobDetail"];
                };
            };
        };
    };
    linkVworkJobQuote: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VworkJobQuoteLinkRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobDetail"];
                };
            };
        };
    };
    retryVworkJobNote: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
                noteId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobDetail"];
                };
            };
        };
    };
    closeVworkJobNoInvoice: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VworkJobReasonRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobDetail"];
                };
            };
        };
    };
    requestVworkJobSheet: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VworkJobSheetRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobDetail"];
                };
            };
        };
    };
    retryVworkJobSheet: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobDetail"];
                };
            };
        };
    };
    createVworkJobInvoice: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VworkJobCreateInvoiceRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobInvoiceResult"];
                };
            };
        };
    };
    unlinkVworkJobInvoice: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VworkJobReasonRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobDetail"];
                };
            };
        };
    };
    reviewVworkJobInvoice: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody?: {
            content: {
                "application/json": components["schemas"]["VworkJobReviewRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobInvoiceReview"];
                };
            };
        };
    };
    linkVworkJobInvoice: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VworkJobLinkRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobDetail"];
                };
            };
        };
    };
    markVworkJobsInvoiced: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VworkJobMarkRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["MarkInvoicedSummary"];
                };
            };
        };
    };
    getWorkflowSync: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["WorkflowSyncStatus"];
                };
            };
        };
    };
    startWorkflowSync: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description Accepted */
            202: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["WorkflowSyncStatus"];
                };
            };
        };
    };
    getGreenLineSync: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["GreenLineSyncStatus"];
                };
            };
        };
    };
    refreshGreenLine: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["GreenLineSyncStatus"];
                };
            };
        };
    };
    getForecastSyncHistory: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["SyncRun"][];
                };
            };
        };
    };
    syncForecast: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["SyncRun"];
                };
            };
        };
    };
    listForecastStaffing: {
        parameters: {
            query?: {
                includeInactive?: boolean;
            };
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["StaffingLine"][];
                };
            };
        };
    };
    createForecastStaffing: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["StaffingRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["StaffingLine"];
                };
            };
        };
    };
    deactivateForecastStaffing: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                id: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["StaffingLine"];
                };
            };
        };
    };
    generateForecastMonth: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                month: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["GenerationResult"];
                };
            };
        };
    };
    listForecastManualItems: {
        parameters: {
            query?: {
                includeInactive?: boolean;
            };
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["ManualItem"][];
                };
            };
        };
    };
    createForecastManualItem: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ManualRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["ManualItem"];
                };
            };
        };
    };
    deactivateForecastManualItem: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                id: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["ManualItem"];
                };
            };
        };
    };
    createForecastGridManualItem: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["GridManualRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["ManualItem"];
                };
            };
        };
    };
    exportForecastGrid: {
        parameters: {
            query: {
                startMonth: string;
            };
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet": string;
                };
            };
        };
    };
    resolveForecastConflict: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ConflictRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["AdjustmentState"];
                };
            };
        };
    };
    archiveEntity: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content?: never;
            };
        };
    };
    getUser: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                userId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StaffMember"];
                };
            };
        };
    };
    updateUser: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                userId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["UpdateStaff"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StaffMember"];
                };
            };
        };
    };
    getEntity: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Entity"];
                };
            };
        };
    };
    renameEntity: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["RenameEntity"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Entity"];
                };
            };
        };
    };
    getWorkItem: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Detail"];
                };
            };
        };
    };
    updateWorkItem: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["UpdateRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Detail"];
                };
            };
        };
    };
    assignVworkJob: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["VworkJobAssignRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobDetail"];
                };
            };
        };
    };
    updateForecastStaffing: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["StaffingRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["StaffingLine"];
                };
            };
        };
    };
    updateForecastManualItem: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                id: string;
            };
            cookie?: never;
        };
        requestBody: {
            content: {
                "application/json": components["schemas"]["ManualRequest"];
            };
        };
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["ManualItem"];
                };
            };
        };
    };
    xeroCallback: {
        parameters: {
            query?: {
                state?: string;
                code?: string;
                error?: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description See Other */
            303: {
                headers: {
                    [name: string]: unknown;
                };
                content?: never;
            };
        };
    };
    getXeroAuthorizationAttempt: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                attemptId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["XeroAuthorizationAttempt"];
                };
            };
        };
    };
    listWorkItems: {
        parameters: {
            query?: {
                entityId?: string;
                stage?: "QUOTED" | "TO_SCHEDULE" | "JOB_CREATED" | "CLOSED";
                xeroStatus?: "DRAFT" | "SENT" | "ACCEPTED" | "DECLINED" | "DELETED" | "INVOICED";
                ownerId?: string;
                followUpDueBy?: string;
                late?: boolean;
                search?: string;
                sort?: "stageEnteredAt" | "quoteNumber" | "customer" | "followUpDate" | "total";
                direction?: "ASC" | "DESC";
                page?: number;
                pageSize?: number;
                archived?: boolean;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["WorkItemPage"];
                };
            };
        };
    };
    getWorkItemOverview: {
        parameters: {
            query?: {
                entityId?: string;
                from?: string;
                to?: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["Overview"];
                };
            };
        };
    };
    getMyWork: {
        parameters: {
            query?: {
                entityId?: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["MyWork"];
                };
            };
        };
    };
    listVworkGroups: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkGroup"][];
                };
            };
        };
    };
    listAssignableStaff: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["StaffOption"][];
                };
            };
        };
    };
    listServiceRequests: {
        parameters: {
            query?: {
                entityId?: string;
                filter?: "OPEN" | "NEEDS_ME" | "UNASSIGNED" | "OVERDUE" | "CLOSED" | "ALL" | "UNSCHEDULED";
                status?: "NEW" | "ASSESSMENT_SCHEDULED" | "AWAITING_QUOTE" | "QUOTE_OUT" | "QUOTE_DECISION" | "JOB_TO_CREATE" | "JOB_TO_SCHEDULE" | "JOB_SCHEDULED" | "READY_TO_INVOICE" | "INVOICE_DRAFT" | "INVOICED" | "CLOSURE_TO_CONFIRM" | "CLOSED" | "PAID";
                search?: string;
                page?: number;
                sort?: "WAITING" | "CUSTOMER" | "REFERENCE";
                direction?: "ASC" | "DESC";
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestPage"];
                };
            };
        };
    };
    getServiceRequestTimeline: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestTimeline"];
                };
            };
        };
    };
    checkServiceRequestDeletion: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                id: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestDeletion"];
                };
            };
        };
    };
    getServiceRequestWorkload: {
        parameters: {
            query?: {
                entityId?: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestWorkload"];
                };
            };
        };
    };
    getServiceRequestRecordLink: {
        parameters: {
            query: {
                entityId: string;
                type: "APPOINTMENT" | "QUOTE" | "JOB";
                recordId: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestRecordLink"];
                };
            };
        };
    };
    getServiceRequestMyWork: {
        parameters: {
            query?: {
                entityId?: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestMyWork"];
                };
            };
        };
    };
    findServiceRequestDuplicates: {
        parameters: {
            query: {
                entityId: string;
                siteAddress?: string;
                contactId?: string;
                excludeId?: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestDuplicate"][];
                };
            };
        };
    };
    getServiceRequestChoices: {
        parameters: {
            query: {
                entityId: string;
                type: "APPOINTMENT" | "QUOTE" | "JOB";
                search?: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ServiceRequestChoices"];
                };
            };
        };
    };
    searchAddresses: {
        parameters: {
            query: {
                search: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": string[];
                };
            };
        };
    };
    getScheduleCalendar: {
        parameters: {
            query: {
                from: string;
                to: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ScheduleCalendar"];
                };
            };
        };
    };
    listScheduleVworkTemplates: {
        parameters: {
            query: {
                entityId: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ScheduleVworkTemplate"][];
                };
            };
        };
    };
    getQuotePreparationTasks: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["PreparationTask"][];
                };
            };
        };
    };
    searchScheduleContacts: {
        parameters: {
            query: {
                entityId: string;
                search: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ScheduleContactOption"][];
                };
            };
        };
    };
    getScheduleChoices: {
        parameters: {
            query: {
                entityId?: string;
                type: string;
                search?: string;
                page?: number;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ScheduleChoices"];
                };
            };
        };
    };
    getAssignedScheduleEntries: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["ScheduleEntry"][];
                };
            };
        };
    };
    getEffectiveModules: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["EffectiveModule"][];
                };
            };
        };
    };
    getCurrentUser: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["MeResponse"];
                };
            };
        };
    };
    getCombinedForecast: {
        parameters: {
            query: {
                entityIds: string[];
                financialYearStart?: string;
            };
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["CombinedView"];
                };
            };
        };
    };
    getXeroConnection: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["XeroConnection"];
                };
            };
        };
    };
    listJobTemplates: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobTemplates"];
                };
            };
        };
    };
    getCreateJobDraft: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                itemId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["CreateJobDraft"];
                };
            };
        };
    };
    availableVworkWorkers: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkAvailableWorker"][];
                };
            };
        };
    };
    listVworkJobs: {
        parameters: {
            query?: {
                tab?: "ALL" | "COMPLETED_NOT_INVOICED" | "INVOICE_CREATED_NOT_SENT" | "INVOICED";
                invoicingStatus?: "NOT_COMPLETED" | "READY_TO_INVOICE" | "INVOICE_CREATED" | "INVOICED" | "NEEDS_REVIEW" | "NO_INVOICE_NEEDED";
                vworkStatus?: string;
                ownerId?: string;
                search?: string;
                sort?: "COMPLETED_AT" | "SCHEDULED_START" | "REFERENCE" | "CUSTOMER" | "UPDATED";
                direction?: "ASC" | "DESC";
                page?: number;
                pageSize?: number;
            };
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobPage"];
                };
            };
        };
    };
    getVworkJob: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkJobDetail"];
                };
            };
        };
    };
    searchVworkJobXeroContacts: {
        parameters: {
            query: {
                search: string;
            };
            header?: never;
            path: {
                entityId: string;
                jobId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["XeroContactOption"][];
                };
            };
        };
    };
    dispatchTemplates: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["VworkAvailableTemplate"][];
                };
            };
        };
    };
    listInvoices: {
        parameters: {
            query?: {
                type?: "ACCREC" | "ACCPAY";
                search?: string;
                status?: "DRAFT" | "SUBMITTED" | "AUTHORISED" | "PAID" | "VOIDED" | "DELETED";
                overdue?: boolean;
                dateField?: "INVOICE_DATE" | "DUE_DATE";
                from?: string;
                to?: string;
                sort?: "DATE" | "DUE_DATE" | "AMOUNT" | "STATUS" | "CONTACT";
                direction?: "ASC" | "DESC";
                page?: number;
                pageSize?: number;
            };
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["InvoicePage"];
                };
            };
        };
    };
    getInvoice: {
        parameters: {
            query?: {
                type?: "ACCREC" | "ACCPAY";
            };
            header?: never;
            path: {
                entityId: string;
                invoiceId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["InvoiceDetail"];
                };
            };
        };
    };
    listInvoiceAttachments: {
        parameters: {
            query?: {
                type?: "ACCREC" | "ACCPAY";
            };
            header?: never;
            path: {
                entityId: string;
                invoiceId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/json": components["schemas"]["InvoiceAttachment"][];
                };
            };
        };
    };
    downloadInvoiceAttachment: {
        parameters: {
            query?: {
                type?: "ACCREC" | "ACCPAY";
                preview?: boolean;
            };
            header?: never;
            path: {
                entityId: string;
                invoiceId: string;
                attachmentId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "application/octet-stream": string;
                };
            };
        };
    };
    getForecast: {
        parameters: {
            query?: {
                financialYearStart?: string;
            };
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["ForecastView"];
                };
            };
        };
    };
    getForecastMonthItems: {
        parameters: {
            query?: {
                direction?: string;
            };
            header?: never;
            path: {
                entityId: string;
                month: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["MonthItems"];
                };
            };
        };
    };
    getForecastGrid: {
        parameters: {
            query: {
                startMonth: string;
                monthCount?: number;
            };
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["Grid"];
                };
            };
        };
    };
    listForecastDocuments: {
        parameters: {
            query?: {
                type?: string;
                includeSettled?: boolean;
                page?: number;
                pageSize?: number;
            };
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["DocumentPage"];
                };
            };
        };
    };
    getForecastDocument: {
        parameters: {
            query?: never;
            header?: never;
            path: {
                entityId: string;
                id: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["StoredDocument"];
                };
            };
        };
    };
    getForecastAudit: {
        parameters: {
            query?: {
                page?: number;
                pageSize?: number;
            };
            header?: never;
            path: {
                entityId: string;
            };
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["AuditPage"];
                };
            };
        };
    };
    hello: {
        parameters: {
            query?: never;
            header?: never;
            path?: never;
            cookie?: never;
        };
        requestBody?: never;
        responses: {
            /** @description OK */
            200: {
                headers: {
                    [name: string]: unknown;
                };
                content: {
                    "*/*": components["schemas"]["HelloResponse"];
                };
            };
        };
    };
}
