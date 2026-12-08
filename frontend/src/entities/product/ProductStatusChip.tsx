import { Chip } from '@mui/material';
import CheckCircleOutline from '@mui/icons-material/CheckCircleOutline';
import EditNoteOutlined from '@mui/icons-material/EditNoteOutlined';
import type { ProductStatus } from './types';

export function ProductStatusChip({ status }: { status: ProductStatus }) {
  return status === 'ACTIVE' ? (
    <Chip size="small" color="success" icon={<CheckCircleOutline />} label="Active" />
  ) : (
    <Chip size="small" variant="outlined" icon={<EditNoteOutlined />} label="Draft" />
  );
}
