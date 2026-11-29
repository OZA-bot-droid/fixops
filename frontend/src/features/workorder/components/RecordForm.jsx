import { useState } from 'react';
import { Field } from '../../../components/ui';
import { reports } from '../api/reportApi';
import { orders } from '../api/workOrderApi';
import { PRIORITIES, labels } from '../utils/constants';
import { positive } from '../utils/ids';
import { ActionModal } from './ActionModal';
import { ScopeText } from './ScopeText';
import { Info } from './Info';
import { LocationField } from './LocationField';

export function RecordForm({ mode, ctx, item, onClose, onSuccess }) {
    const editing = mode === 'editReport', conversion = mode === 'convert', isReport = mode === 'newReport' || editing;
    const [loc, setLoc] = useState(item?.locationId ?? '');
    return <ActionModal
            title={editing ? '신고 수정' : conversion ? '신고 기반 작업지시 생성' : isReport ? '신고 등록' : '작업지시 등록'}
            onClose={onClose}
            onSuccess={onSuccess}
            build={f => { const title = String(f.get('title') ?? '').trim(); if (!title || title.length > 200)
        throw new Error('제목을 1~200자로 입력해 주세요.'); const values = { locationId: positive(loc), title, description: String(f.get('description') ?? '') }; if (editing)
        return values; return { ...ctx.scope, ...values, ...(!isReport ? { reportId: conversion ? item.id : null, assetId: positive(f.get('assetId'), true), relatedWorkOrderId: positive(f.get('relatedWorkOrderId'), true), priority: f.get('priority') } : {}) }; }}
            execute={body => editing ? reports.update(item.id, body) : isReport ? reports.create(body) : orders.create(body)}>
        <ScopeText {...ctx}/>
        {conversion ? <Info items={[['원본 신고', `#${item.id}`], ['신고 위치', `#${item.locationId}`]]}/> : <LocationField scope={ctx.scope} value={loc} onChange={setLoc}/>}
        <Field label="제목" name="title" required maxLength={200} defaultValue={item?.title ?? ''}/>
        <Field label="내용" name="description" as="textarea" defaultValue={item?.description ?? ''}/>
        {!isReport && <>
            <Field label="우선순위" name="priority" as="select" defaultValue="MEDIUM">
                {PRIORITIES.map(p => <option key={p} value={p}>
                    {labels[p]}
                </option>)}
            </Field>
            <Field label="설비 ID (선택)" name="assetId" type="number" min="1"/>
            <Field label="연관 작업지시 ID (선택)" name="relatedWorkOrderId" type="number" min="1"/>
        </>}
    </ActionModal>;
}
